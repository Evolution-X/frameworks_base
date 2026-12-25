/*
 * Copyright (C) 2026 crDroid Android Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.security.trickystore;

import android.app.ActivityThread;
import android.hardware.security.keymint.KeyParameter;
import android.hardware.security.keymint.Tag;
import android.os.Binder;
import android.os.IBinder;
import android.os.Process;
import android.os.ServiceManager;
import android.security.keymaster.KeymasterDefs;
import android.security.postprocessor.CertificateChain;
import android.security.postprocessor.IKeystoreCertificatePostProcessor;
import android.security.postprocessor.KeyMaterial;
import android.util.Log;

import com.android.internal.org.bouncycastle.asn1.ASN1Encodable;
import com.android.internal.org.bouncycastle.asn1.ASN1OctetString;
import com.android.internal.org.bouncycastle.asn1.ASN1Primitive;
import com.android.internal.org.bouncycastle.asn1.ASN1Sequence;
import com.android.internal.org.bouncycastle.asn1.ASN1Set;
import com.android.internal.org.bouncycastle.asn1.ASN1TaggedObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import javax.security.auth.x500.X500Principal;

/**
 * keystore2 certificate post-processor. Only TrickyStore targets with a keybox
 * loaded are touched; everything else gets the stock Keystore answer.
 *
 * @hide
 */
@android.annotation.Hide
public final class CertProcessorService extends IKeystoreCertificatePostProcessor.Stub {
    private static final String TAG = "CertProcessorService";

    static final String SERVICE_NAME = "trickystore_cert_processor.service";

    private static final int TAG_ATTESTATION_APPLICATION_ID = 709;

    private static volatile CertProcessorService sInstance;

    /** The processor for {@code uid}, or null if it is not a target or there is no keybox. */
    public static IBinder getForCaller(int uid) {
        final long token = Binder.clearCallingIdentity();
        try {
            return isEligible(packagesForUid(uid)) ? sInstance : null;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @Override
    public CertificateChain processKeystoreCertificates(CertificateChain in) {
        final int uid = Binder.getCallingUid();
        final long token = Binder.clearCallingIdentity();
        try {
            return processCertificates(in, uid);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static CertificateChain processCertificates(CertificateChain in, int uid) {
        if (in == null || in.leafCertificate == null || in.leafCertificate.length == 0) {
            return in;
        }
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            X509Certificate leaf = (X509Certificate) factory.generateCertificate(
                    new ByteArrayInputStream(in.leafCertificate));

            // keystore2 does not pass the caller here; the attested application id
            // in the leaf names the requesting packages.
            String[] packages = packagesFromLeaf(leaf);
            if (uid != Process.KEYSTORE_UID) {
                // An app only gets its own certificates signed.
                String[] own = packagesForUid(uid);
                if (packages == null || own == null
                        || !Arrays.asList(own).containsAll(Arrays.asList(packages))) {
                    return in;
                }
            }
            if (!isEligible(packages)) {
                return in;
            }

            Collection<? extends Certificate> rest = (in.remainingChain == null
                    || in.remainingChain.length == 0)
                    ? Collections.emptyList()
                    : factory.generateCertificates(new ByteArrayInputStream(in.remainingChain));

            List<Certificate> chain = new ArrayList<>(rest.size() + 1);
            chain.add(leaf);
            chain.addAll(rest);
            Certificate[] original = chain.toArray(new Certificate[0]);

            Certificate[] hacked = CertificateHacker.hackCertificateChain(original, packages);
            if (hacked == null || hacked == original || hacked.length == 0) {
                return in;
            }

            CertificateChain out = new CertificateChain();
            out.leafCertificate = hacked[0].getEncoded();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            for (int i = 1; i < hacked.length; i++) {
                baos.write(hacked[i].getEncoded());
            }
            out.remainingChain = baos.toByteArray();
            Log.i(TAG, "Re-signed attestation leaf with keybox (" + hacked.length
                    + " certificates)");
            return out;
        } catch (CertificateException | IOException e) {
            Log.w(TAG, "Failed to post-process certificate chain: " + e);
            return in;
        }
    }

    @Override
    public KeyMaterial generateSoftwareAttestation(
            KeyParameter[] params, int securityLevel, int callerUid) {
        // Only keystore2 may act for another UID; everyone else acts for themselves.
        final boolean isKeystore = Binder.getCallingUid() == Process.KEYSTORE_UID;
        final int uid = isKeystore ? callerUid : Binder.getCallingUid();
        final long token = Binder.clearCallingIdentity();
        try {
            return generateAttestation(params, securityLevel, uid, isKeystore);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static KeyMaterial generateAttestation(
            KeyParameter[] params, int securityLevel, int callerUid, boolean isKeystore) {
        String[] packages = packagesForUid(callerUid);
        if (!isEligible(packages)) {
            // keystore2 returns the original KeyMint error for non-targets.
            throw new IllegalStateException("uid " + callerUid + " is not a TrickyStore target");
        }

        CertificateGenerator.KeyGenParameters kpParams = new CertificateGenerator.KeyGenParameters();
        kpParams.packages = packages;
        for (KeyParameter p : params) {
            int tag = p.tag;
            if (tag == Tag.ALGORITHM) {
                kpParams.algorithm = p.value.getAlgorithm();
            } else if (tag == Tag.KEY_SIZE) {
                kpParams.keySize = p.value.getInteger();
            } else if (tag == Tag.EC_CURVE) {
                kpParams.ecCurve = p.value.getEcCurve();
            } else if (tag == Tag.PURPOSE) {
                kpParams.purpose.add(p.value.getKeyPurpose());
            } else if (tag == Tag.DIGEST) {
                kpParams.digest.add(p.value.getDigest());
            } else if (tag == Tag.PADDING) {
                kpParams.padding.add(p.value.getPaddingMode());
            } else if (tag == Tag.ATTESTATION_CHALLENGE) {
                kpParams.attestationChallenge = p.value.getBlob();
            } else if (tag == Tag.RSA_PUBLIC_EXPONENT) {
                kpParams.rsaPublicExponent = BigInteger.valueOf(p.value.getLongInteger());
            } else if (tag == Tag.RSA_OAEP_MGF_DIGEST) {
                kpParams.rsaOaepMgfDigest.add(p.value.getDigest());
            } else if (tag == Tag.CERTIFICATE_SERIAL) {
                kpParams.certificateSerial = new BigInteger(1, p.value.getBlob());
            } else if (tag == Tag.CERTIFICATE_NOT_BEFORE) {
                kpParams.certificateNotBefore = new Date(p.value.getDateTime());
            } else if (tag == Tag.CERTIFICATE_NOT_AFTER) {
                kpParams.certificateNotAfter = new Date(p.value.getDateTime());
            } else if (tag == Tag.CERTIFICATE_SUBJECT) {
                kpParams.certificateSubject = new X500Principal(p.value.getBlob());
            } else if (tag == Tag.ATTESTATION_ID_BRAND) {
                // Device ids are only attested when the app asked for them, with the
                // values AndroidKeyStore already resolved for the request.
                kpParams.brand = p.value.getBlob();
            } else if (tag == Tag.ATTESTATION_ID_DEVICE) {
                kpParams.device = p.value.getBlob();
            } else if (tag == Tag.ATTESTATION_ID_PRODUCT) {
                kpParams.product = p.value.getBlob();
            } else if (tag == Tag.ATTESTATION_ID_MANUFACTURER) {
                kpParams.manufacturer = p.value.getBlob();
            } else if (tag == Tag.ATTESTATION_ID_MODEL) {
                kpParams.model = p.value.getBlob();
            } else if (tag == Tag.ATTESTATION_APPLICATION_ID) {
                if (isKeystore) kpParams.attestationApplicationId = p.value.getBlob();
            } else {
                kpParams.addUserAuthParameter(p);
            }
        }

        if (kpParams.algorithm == 0) {
            kpParams.algorithm = KeymasterDefs.KM_ALGORITHM_EC;
        }
        if (kpParams.keySize == 0) {
            kpParams.keySize = kpParams.algorithm == KeymasterDefs.KM_ALGORITHM_RSA ? 2048 : 256;
        }
        if (kpParams.certificateSubject == null) {
            kpParams.certificateSubject = new X500Principal("CN=Android Keystore Key");
        }
        if (kpParams.certificateSerial == null) {
            kpParams.certificateSerial = new BigInteger(63, new SecureRandom());
        }
        if (kpParams.certificateNotBefore == null) {
            kpParams.certificateNotBefore = new Date();
        }
        if (kpParams.certificateNotAfter == null) {
            Calendar cal = Calendar.getInstance();
            cal.add(Calendar.YEAR, 1);
            kpParams.certificateNotAfter = cal.getTime();
        }

        KeyPair kp = CertificateGenerator.generateKeyPair(kpParams);
        if (kp == null) {
            throw new IllegalStateException("Failed to generate software key pair");
        }
        List<Certificate> chain = CertificateGenerator.generateCertificateChain(
                kp, kpParams, securityLevel, callerUid);
        if (chain == null || chain.isEmpty()) {
            throw new IllegalStateException("Failed to generate software certificate chain");
        }

        KeyMaterial out = new KeyMaterial();
        out.keyData = kp.getPrivate().getEncoded();
        try {
            out.certificate = chain.get(0).getEncoded();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            for (int i = 1; i < chain.size(); i++) {
                baos.write(chain.get(i).getEncoded());
            }
            out.certificateChain = baos.toByteArray();
        } catch (IOException | CertificateException e) {
            throw new IllegalStateException("Failed to encode software certificate", e);
        }
        Log.i(TAG, "Generated software attestation (" + chain.size() + " certificates)");
        return out;
    }

    private static boolean isEligible(String[] packages) {
        if (packages == null || packages.length == 0) return false;
        try {
            TrickyStoreService service = TrickyStoreService.getInstance();
            if (!service.isAttestationTarget(-1, packages)) return false;
            if (!service.hasKeyboxes()) {
                service.refreshKeyBox();
            }
            return service.hasKeyboxes();
        } catch (Throwable t) {
            Log.w(TAG, "Failed to resolve TrickyStore target: " + t);
            return false;
        }
    }

    private static String[] packagesForUid(int uid) {
        try {
            if (ActivityThread.getPackageManager() == null) return null;
            return ActivityThread.getPackageManager().getPackagesForUid(uid);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to resolve packages for uid " + uid + ": " + t);
            return null;
        }
    }

    /** Package names from the leaf's AttestationApplicationId (tag 709), or null. */
    private static String[] packagesFromLeaf(X509Certificate leaf) {
        try {
            byte[] ext = leaf.getExtensionValue(CertificateGenerator.ATTESTATION_OID.getId());
            if (ext == null) return null;
            ASN1Sequence keyDescription = ASN1Sequence.getInstance(
                    ASN1OctetString.getInstance(ext).getOctets());
            if (keyDescription.size() < 8) return null;
            // softwareEnforced, then teeEnforced as a fallback.
            for (int index : new int[] {6, 7}) {
                ASN1Sequence list = ASN1Sequence.getInstance(keyDescription.getObjectAt(index));
                for (ASN1Encodable element : list) {
                    ASN1TaggedObject tagged = ASN1TaggedObject.getInstance(element);
                    if (tagged.getTagNo() != TAG_ATTESTATION_APPLICATION_ID) continue;
                    byte[] appId = ASN1OctetString.getInstance(
                            tagged.getBaseObject().toASN1Primitive()).getOctets();
                    ASN1Sequence seq = ASN1Sequence.getInstance(ASN1Primitive.fromByteArray(appId));
                    ASN1Set infos = ASN1Set.getInstance(seq.getObjectAt(0));
                    List<String> names = new ArrayList<>(infos.size());
                    for (ASN1Encodable info : infos) {
                        ASN1Sequence pkg = ASN1Sequence.getInstance(info);
                        names.add(new String(ASN1OctetString.getInstance(pkg.getObjectAt(0))
                                .getOctets(), StandardCharsets.UTF_8));
                    }
                    return names.toArray(new String[0]);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to read attested application id: " + e);
        }
        return null;
    }

    public static void register() {
        try {
            CertProcessorService service = new CertProcessorService();
            sInstance = service;
            ServiceManager.addService(SERVICE_NAME, service);
            Log.i(TAG, "Registered " + SERVICE_NAME);
        } catch (Throwable t) {
            Log.e(TAG, "Failed to register " + SERVICE_NAME, t);
        }
    }
}
