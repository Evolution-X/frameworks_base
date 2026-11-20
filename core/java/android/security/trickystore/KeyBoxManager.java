package android.security.trickystore;

import android.util.Log;

import com.android.internal.org.bouncycastle.asn1.ASN1InputStream;
import com.android.internal.org.bouncycastle.asn1.ASN1ObjectIdentifier;
import com.android.internal.org.bouncycastle.asn1.ASN1Primitive;
import com.android.internal.org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import com.android.internal.org.bouncycastle.asn1.pkcs.RSAPrivateKey;
import com.android.internal.org.bouncycastle.asn1.sec.ECPrivateKey;
import com.android.internal.org.bouncycastle.asn1.x9.ECNamedCurveTable;
import com.android.internal.org.bouncycastle.asn1.x9.X9ECParameters;
import com.android.internal.org.bouncycastle.asn1.x500.X500Name;
import com.android.internal.org.bouncycastle.cert.X509CertificateHolder;
import com.android.internal.org.bouncycastle.crypto.params.ECDomainParameters;
import com.android.internal.org.bouncycastle.crypto.params.ECPrivateKeyParameters;
import com.android.internal.org.bouncycastle.jcajce.provider.asymmetric.ec.BCECPrivateKey;
import com.android.internal.org.bouncycastle.jcajce.provider.asymmetric.ec.KeyFactorySpi.EC;
import com.android.internal.org.bouncycastle.jcajce.provider.asymmetric.rsa.KeyFactorySpi;
import com.android.internal.org.bouncycastle.jce.provider.BouncyCastleProvider;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPrivateCrtKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @hide
 */
@android.annotation.Hide
public class KeyBoxManager {
    private static final String TAG = "KeyBoxManager";

    private volatile Map<String, KeyBox> mKeyboxes = new ConcurrentHashMap<>();
    
    private static final Pattern PEM_HEADER = Pattern.compile("-----BEGIN ([^-]+)-----");
    private static final Pattern XML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern ZERO_WIDTH = Pattern.compile("[\\u200B-\\u200D\\u2060\\uFEFF]");

    /** @hide */
    @android.annotation.Hide
    public static class KeyBox {
        /** Algorithm of the signing key, "EC" or "RSA". */
        public final String algorithm;
        public final KeyPair keyPair;
        public final List<Certificate> certificates;
        private volatile X500Name mIssuerSubject;

        public KeyBox(String algorithm, KeyPair keyPair, List<Certificate> certificates) {
            this.algorithm = algorithm;
            this.keyPair = keyPair;
            this.certificates = certificates;
        }

        public X500Name getIssuerSubject() throws java.io.IOException,
                CertificateEncodingException {
            X500Name subject = mIssuerSubject;
            if (subject != null) return subject;
            synchronized (this) {
                subject = mIssuerSubject;
                if (subject == null) {
                    subject = new X509CertificateHolder(certificates.get(0).getEncoded())
                            .getSubject();
                    mIssuerSubject = subject;
                }
            }
            return subject;
        }
    }

    public void clear() {
        // Publish a fresh map instead of clearing the map a concurrent attestation
        // might already be reading.
        mKeyboxes = new ConcurrentHashMap<>();
        AttestationUtils.invalidateFallbackBootState();
        Log.i(TAG, "Keyboxes cleared");
    }

    public boolean hasKeyboxes() {
        return !mKeyboxes.isEmpty();
    }

    public KeyBox getKeybox(String algorithm) {
        return mKeyboxes.get(algorithm);
    }

    /**
     * Keybox that signs a leaf whose own key is [subjectAlgorithm] ("EC" or "RSA").
     * Prefers the keybox of the same algorithm. A keybox with only the other one still
     * works, because a certificate's issuer key doesn't have to match its subject key,
     * so an EC-only or RSA-only keybox doesn't leave the other algorithm unattested.
     * Callers must sign with {@link KeyBox#algorithm}, not the subject's.
     *
     * @return null only if no keybox is loaded
     */
    public KeyBox getKeyboxForLeaf(String subjectAlgorithm) {
        // One read of the map, so a concurrent refresh can't swap it between lookups.
        final Map<String, KeyBox> keyboxes = mKeyboxes;
        final KeyBox exact = keyboxes.get(subjectAlgorithm);
        if (exact != null) return exact;
        final KeyBox other = keyboxes.get("EC".equals(subjectAlgorithm) ? "RSA" : "EC");
        if (other != null) {
            Log.i(TAG, "No " + subjectAlgorithm + " keybox, signing with " + other.algorithm);
        }
        return other;
    }

    /** Upper bound for a keybox document; real ones are a few KiB. */
    private static final int MAX_KEYBOX_XML_CHARS = 1024 * 1024;

    /**
     * True for a document that must never reach the XML parser: oversized, or
     * declaring a DTD or entities. Keyboxes use neither, and entity expansion is
     * the classic way to make a small document blow up during parsing.
     */
    private static boolean unsafeXml(String xml) {
        if (xml.length() > MAX_KEYBOX_XML_CHARS) return true;
        String upper = sanitizeXml(xml).toUpperCase(Locale.ROOT);
        return upper.contains("<!DOCTYPE") || upper.contains("<!ENTITY");
    }

    /**
     * Parses [xmlContent] and, if it is acceptable, replaces the loaded keyboxes.
     * A truncated or keyless document leaves the previously loaded keyboxes untouched,
     * so one bad refresh can't take attestation down.
     *
     * @return false if the document was rejected as incomplete or holds no usable key,
     *         true otherwise
     */
    public boolean parseKeybox(String xmlContent) {
        // Parse into a private map and publish it at the end, so a concurrent
        // attestation never sees a half-filled or empty keybox mid-refresh.
        Map<String, KeyBox> next = new ConcurrentHashMap<>();
        if (xmlContent == null || xmlContent.isEmpty()) {
            mKeyboxes = next;
            AttestationUtils.invalidateFallbackBootState();
            return true;
        }
        if (unsafeXml(xmlContent)) {
            Log.w(TAG, "Rejecting oversized or unsafe keybox document, keeping the loaded keyboxes");
            return false;
        }
        if (!parseInto(next, xmlContent)) return false;
        if (next.isEmpty()) {
            Log.e(TAG, "Keybox holds no usable key, keeping the loaded keyboxes");
            return false;
        }
        mKeyboxes = next;
        AttestationUtils.invalidateFallbackBootState();
        return true;
    }

    /**
     * Dry run of {@link #parseKeybox}: runs the checks the framework applies when it loads a
     * keybox, without loading anything. Lets a caller refuse a keybox up front instead of
     * storing one that silently never takes effect. The work includes a sign and verify per
     * key, so keep it off latency-sensitive paths.
     *
     * @param rawXml keybox XML text; decode a base64 payload with
     *               {@link TrickyStoreService#decodeKeybox} first
     * @return null if the keybox would load, otherwise a short reason
     */
    public static String validate(String rawXml) {
        if (rawXml == null || rawXml.trim().isEmpty()) return "Keybox is empty";
        if (unsafeXml(rawXml)) {
            return "Keybox is oversized or contains prohibited XML declarations";
        }
        String problem = TrickyStoreService.keyboxProblem(rawXml);
        if (problem != null) return problem;
        Map<String, KeyBox> parsed = new ConcurrentHashMap<>();
        if (!new KeyBoxManager().parseInto(parsed, rawXml)) {
            return "Incomplete or truncated keybox";
        }
        return parsed.isEmpty() ? "No key passed validation" : null;
    }

    /**
     * Parses [xmlContent] into [next] without touching the loaded keyboxes.
     *
     * @return false if the document was rejected as incomplete, true if [next] is to be used
     */
    private boolean parseInto(Map<String, KeyBox> next, String xmlContent) {
        // Truncation is detected by well-formedness, not by NumberOfKeyboxes: the root
        // element must have closed for a parse failure to still be usable.
        int depth = 0;
        boolean rootClosed = false;

        try {
            xmlContent = sanitizeXml(xmlContent);
            XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
            XmlPullParser parser = factory.newPullParser();
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            parser.setInput(new StringReader(xmlContent));

            int currentKeyIndex = -1;
            String currentAlgorithm = null;
            String privateKeyPem = null;
            List<String> certificatePems = new ArrayList<>();
            StringBuilder privateKeyBuilder = null;
            StringBuilder certBuilder = null;
            boolean inKey = false;
            boolean inPrivateKey = false;
            boolean inCertificateChain = false;
            boolean inCertificate = false;
            boolean inNumberOfKeyboxes = false;
            StringBuilder numberOfKeyboxesBuilder = null;
            Integer declaredKeyboxCount = null;
            // NumberOfKeyboxes counts <Keybox> elements, each of which normally holds
            // both an ECDSA and an RSA <Key>, so count boxes and not keys.
            int parsedKeyboxCount = 0;
            boolean sawKeyboxTag = false;
            boolean boxHasKey = false;
            int parsedKeyCount = 0;

            int eventType = parser.getEventType();
            while (eventType != XmlPullParser.END_DOCUMENT) {
                String tagName = parser.getName();
                if (eventType == XmlPullParser.START_TAG) {
                    depth++;
                } else if (eventType == XmlPullParser.END_TAG && --depth == 0) {
                    rootClosed = true;
                }

                switch (eventType) {
                    case XmlPullParser.START_TAG:
                        if ("Keybox".equals(tagName)) {
                            sawKeyboxTag = true;
                            boxHasKey = false;
                        } else if ("Key".equals(tagName)) {
                            inKey = true;
                            currentKeyIndex++;
                            currentAlgorithm = parser.getAttributeValue(null, "algorithm");
                            privateKeyPem = null;
                            certificatePems.clear();
                            privateKeyBuilder = null;
                            certBuilder = null;
                        } else if ("PrivateKey".equals(tagName) && inKey) {
                            inPrivateKey = true;
                            privateKeyBuilder = new StringBuilder();
                        } else if ("CertificateChain".equals(tagName) && inKey) {
                            inCertificateChain = true;
                        } else if ("Certificate".equals(tagName) && inCertificateChain) {
                            inCertificate = true;
                            certBuilder = new StringBuilder();
                        } else if ("NumberOfKeyboxes".equals(tagName) && !inKey) {
                            inNumberOfKeyboxes = true;
                            numberOfKeyboxesBuilder = new StringBuilder();
                        }
                        break;

                    case XmlPullParser.TEXT:
                        String text = parser.getText();
                        if (text != null) {
                            if (inPrivateKey && privateKeyBuilder != null) {
                                privateKeyBuilder.append(text);
                            } else if (inCertificate && certBuilder != null) {
                                certBuilder.append(text);
                            } else if (inNumberOfKeyboxes && numberOfKeyboxesBuilder != null) {
                                numberOfKeyboxesBuilder.append(text);
                            }
                        }
                        break;

                    case XmlPullParser.END_TAG:
                        if ("PrivateKey".equals(tagName)) {
                            if (privateKeyBuilder != null) {
                                String pem = privateKeyBuilder.toString().trim();
                                if (!pem.isEmpty()) {
                                    privateKeyPem = pem;
                                }
                                privateKeyBuilder = null;
                            }
                            inPrivateKey = false;
                        } else if ("Certificate".equals(tagName)) {
                            if (certBuilder != null) {
                                String pem = certBuilder.toString().trim();
                                if (!pem.isEmpty()) {
                                    certificatePems.add(pem);
                                }
                                certBuilder = null;
                            }
                            inCertificate = false;
                        } else if ("CertificateChain".equals(tagName)) {
                            inCertificateChain = false;
                        } else if ("NumberOfKeyboxes".equals(tagName)) {
                            if (numberOfKeyboxesBuilder != null) {
                                try {
                                    declaredKeyboxCount =
                                            Integer.parseInt(numberOfKeyboxesBuilder.toString().trim());
                                } catch (NumberFormatException ignored) {
                                }
                                numberOfKeyboxesBuilder = null;
                            }
                            inNumberOfKeyboxes = false;
                        } else if ("Key".equals(tagName)) {
                            inKey = false;
                            if (currentAlgorithm != null && privateKeyPem != null && !certificatePems.isEmpty()) {
                                if (processKeybox(next, currentAlgorithm, privateKeyPem,
                                        certificatePems)) {
                                    parsedKeyCount++;
                                    boxHasKey = true;
                                }
                            }
                        } else if ("Keybox".equals(tagName)) {
                            if (boxHasKey) parsedKeyboxCount++;
                            boxHasKey = false;
                        }
                        break;
                }

                eventType = parser.next();
            }

            // A document without <Keybox> wrappers holds a single implicit box.
            if (!sawKeyboxTag && parsedKeyCount > 0) parsedKeyboxCount = 1;
            // NumberOfKeyboxes is advisory. Generators disagree on what it counts (the
            // <Keybox> wrappers or the <Key> elements) and some write a value that matches
            // neither, which TEESimulator-RS and AlwaysStrong accept as well: they iterate
            // every <Key> they find. So a mismatch is only logged. A truncated download is
            // caught by the parse failure below, and a document that yields no key at all
            // is still rejected so it can't wipe the loaded keyboxes.
            if (declaredKeyboxCount != null && declaredKeyboxCount > 0 && parsedKeyCount == 0) {
                Log.e(TAG, "Keybox XML declares " + declaredKeyboxCount
                        + " keybox(es) but no complete key parsed — rejecting, keeping the"
                        + " current keyboxes");
                return false;
            }
            if (declaredKeyboxCount != null
                    && declaredKeyboxCount != parsedKeyboxCount
                    && declaredKeyboxCount != parsedKeyCount) {
                Log.w(TAG, "Keybox XML declares " + declaredKeyboxCount + " keybox(es), parsed "
                        + parsedKeyboxCount + " box(es) / " + parsedKeyCount
                        + " key(s); NumberOfKeyboxes is advisory, using what parsed");
            }

            Log.i(TAG, "Parsed " + next.size() + " keyboxes");
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to parse keybox XML", e);
            if (!rootClosed || next.isEmpty()) {
                // Cut off before the root element closed (an interrupted download), or
                // nothing usable came out: keep what is loaded instead of publishing a
                // partial or empty set.
                Log.e(TAG, "Keybox XML looks truncated or unusable — keeping the current keyboxes");
                return false;
            }
            // Complete document with trailing garbage: everything before it parsed.
            return true;
        }
    }

    /** Validates one key and adds it to the temporary parse map; false if it was rejected. */
    private boolean processKeybox(Map<String, KeyBox> target, String algorithm,
            String privateKeyPem, List<String> certificatePems) {
        try {
            String normalizedAlgorithm;
            switch (algorithm.toLowerCase()) {
                case "ec":
                case "ecdsa":
                    normalizedAlgorithm = "EC";
                    break;
                case "rsa":
                    normalizedAlgorithm = "RSA";
                    break;
                default:
                    normalizedAlgorithm = algorithm;
            }

            PrivateKey privateKey = parsePrivateKey(privateKeyPem, normalizedAlgorithm);
            List<Certificate> certificates = new ArrayList<>();
            CertificateFactory certFactory = CertificateFactory.getInstance("X.509");

            for (String certPem : certificatePems) {
                byte[] certBytes = parsePemContent(certPem);
                Certificate cert = certFactory.generateCertificate(new ByteArrayInputStream(certBytes));
                certificates.add(cert);
            }

            if (certificates.isEmpty()) return false;

            if (!normalizedAlgorithm.equalsIgnoreCase(privateKey.getAlgorithm())) {
                Log.e(TAG, "Private key has unexpected algorithm: " + normalizedAlgorithm);
                return false;
            }

            // Chains aren't always leaf first, and the issuer subject is read from index 0.
            // Finding the leaf also proves the private key belongs to one of the certificates.
            certificates = orderChain(privateKey, normalizedAlgorithm, certificates);
            X509Certificate issuer = (X509Certificate) certificates.get(0);
            validateCertificateChain(certificates);

            KeyPair keyPair = new KeyPair(issuer.getPublicKey(), privateKey);
            target.put(normalizedAlgorithm,
                    new KeyBox(normalizedAlgorithm, keyPair, certificates));
            Log.i(TAG, "Validated keybox for algorithm: " + normalizedAlgorithm);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Invalid keybox for algorithm: " + algorithm, e);
            return false;
        }
    }

    private static void verifyPrivateKey(PrivateKey privateKey, PublicKey publicKey,
            String algorithm) throws Exception {
        boolean ec = "EC".equals(algorithm);
        String sigAlgorithm = ec ? "SHA256withECDSA" : "SHA256withRSA";
        byte[] challenge = new byte[32];
        new SecureRandom().nextBytes(challenge);
        Signature signer = ec
                ? Signature.getInstance(sigAlgorithm, new BouncyCastleProvider())
                : Signature.getInstance(sigAlgorithm);
        signer.initSign(privateKey);
        signer.update(challenge);
        byte[] signature = signer.sign();
        Signature verifier = ec
                ? Signature.getInstance(sigAlgorithm, new BouncyCastleProvider())
                : Signature.getInstance(sigAlgorithm);
        verifier.initVerify(publicKey);
        verifier.update(challenge);
        if (!verifier.verify(signature)) {
            throw new java.security.InvalidKeyException(
                    "Private key does not correspond to keybox certificate");
        }
    }

    /**
     * Returns [certificates] as a single leaf-to-root path for [privateKey]: the leaf is
     * the one certificate whose public key matches the private key (proved by signing and
     * verifying a challenge), and each following certificate is the one that issued the
     * previous. Exact duplicates are dropped. An ambiguous leaf, or a certificate that
     * isn't on the path, is rejected. The path isn't required to end in a self-signed
     * root, so an incomplete chain loads as it always did.
     */
    private static List<Certificate> orderChain(PrivateKey privateKey, String algorithm,
            List<Certificate> certificates) throws Exception {
        List<X509Certificate> unique = new ArrayList<>();
        for (Certificate certificate : certificates) {
            X509Certificate candidate = (X509Certificate) certificate;
            boolean seen = false;
            for (X509Certificate known : unique) {
                if (known.equals(candidate)) {
                    seen = true;
                    break;
                }
            }
            if (!seen) unique.add(candidate);
        }

        X509Certificate leaf = null;
        for (X509Certificate candidate : unique) {
            if (!algorithm.equalsIgnoreCase(candidate.getPublicKey().getAlgorithm())) continue;
            try {
                verifyPrivateKey(privateKey, candidate.getPublicKey(), algorithm);
            } catch (Exception e) {
                continue;
            }
            if (leaf != null) {
                throw new java.security.cert.CertificateException(
                        "More than one certificate matches the private key");
            }
            leaf = candidate;
        }
        if (leaf == null) {
            throw new java.security.cert.CertificateException(
                    "No certificate matches the private key");
        }

        List<Certificate> ordered = new ArrayList<>();
        List<X509Certificate> remaining = new ArrayList<>(unique);
        X509Certificate current = leaf;
        while (true) {
            ordered.add(current);
            remaining.remove(current);
            if (current.getIssuerX500Principal().equals(current.getSubjectX500Principal())) {
                try {
                    current.verify(current.getPublicKey());
                    break;
                } catch (Exception ignored) {
                    // Self-issued but not self-signed: a key rotation, keep walking.
                }
            }
            X509Certificate next = null;
            for (X509Certificate candidate : remaining) {
                if (!candidate.getSubjectX500Principal()
                        .equals(current.getIssuerX500Principal())) {
                    continue;
                }
                try {
                    current.verify(candidate.getPublicKey());
                } catch (Exception e) {
                    continue;
                }
                next = candidate;
                break;
            }
            if (next == null) break;
            current = next;
        }
        if (!remaining.isEmpty()) {
            throw new java.security.cert.CertificateException(
                    "Chain contains certificates that are not on the path from the leaf");
        }
        return ordered;
    }

    /**
     * Checks that each certificate was issued by the next one. Validity dates are
     * deliberately not enforced, so a keybox with an expired certificate keeps loading.
     */
    private static void validateCertificateChain(List<Certificate> certificates)
            throws Exception {
        for (int i = 0; i + 1 < certificates.size(); i++) {
            X509Certificate certificate = (X509Certificate) certificates.get(i);
            X509Certificate issuer = (X509Certificate) certificates.get(i + 1);
            if (!certificate.getIssuerX500Principal().equals(issuer.getSubjectX500Principal())) {
                throw new java.security.cert.CertificateException(
                        "Certificate issuer does not match next certificate at index " + i);
            }
            certificate.verify(issuer.getPublicKey());
        }
    }

    private PrivateKey parsePrivateKey(String pem, String algorithm) throws Exception {
        String pemType = detectPemType(pem);
        byte[] keyBytes = parsePemContent(pem);

        if ("EC PRIVATE KEY".equals(pemType)
                || ("EC".equals(algorithm) && pemType == null)) {
            return parseEcPrivateKey(keyBytes, algorithm);
        }

        if ("RSA PRIVATE KEY".equals(pemType)
                || ("RSA".equals(algorithm) && pemType == null)) {
            return parseRsaPrivateKey(keyBytes);
        }

        if ("PRIVATE KEY".equals(pemType) || "ENCRYPTED PRIVATE KEY".equals(pemType)) {
            PrivateKeyInfo pkInfo = PrivateKeyInfo.getInstance(keyBytes);
            if ("RSA".equals(algorithm)) {
                return new KeyFactorySpi().generatePrivate(pkInfo);
            }
            if ("EC".equals(algorithm)) {
                return new EC().generatePrivate(pkInfo);
            }
            PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
            return KeyFactory.getInstance(algorithm).generatePrivate(spec);
        }

        PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
        return KeyFactory.getInstance(algorithm).generatePrivate(spec);
    }

    private PrivateKey parseEcPrivateKey(byte[] keyBytes, String algorithm) throws Exception {
        try (ASN1InputStream asn1In = new ASN1InputStream(keyBytes)) {
            ASN1Primitive asn1 = asn1In.readObject();
            try {
                ECPrivateKey ecPrivateKey = ECPrivateKey.getInstance(asn1);
                X9ECParameters ecParams = ECNamedCurveTable.getByOID(
                        (ASN1ObjectIdentifier) ecPrivateKey.getParameters());
                ECDomainParameters domainParams = new ECDomainParameters(
                        ecParams.getCurve(), ecParams.getG(), ecParams.getN(), ecParams.getH());
                ECPrivateKeyParameters privParams = new ECPrivateKeyParameters(
                        ecPrivateKey.getKey(), domainParams);
                return new BCECPrivateKey(algorithm, privParams, null);
            } catch (Exception e) {
                PrivateKeyInfo pkInfo = PrivateKeyInfo.getInstance(asn1);
                return new EC().generatePrivate(pkInfo);
            }
        }
    }

    private PrivateKey parseRsaPrivateKey(byte[] keyBytes) throws Exception {
        try (ASN1InputStream asn1In = new ASN1InputStream(keyBytes)) {
            ASN1Primitive asn1 = asn1In.readObject();
            try {
                RSAPrivateKey rsaPrivateKey = RSAPrivateKey.getInstance(asn1);
                RSAPrivateCrtKeySpec rsaSpec = new RSAPrivateCrtKeySpec(
                        rsaPrivateKey.getModulus(),
                        rsaPrivateKey.getPublicExponent(),
                        rsaPrivateKey.getPrivateExponent(),
                        rsaPrivateKey.getPrime1(),
                        rsaPrivateKey.getPrime2(),
                        rsaPrivateKey.getExponent1(),
                        rsaPrivateKey.getExponent2(),
                        rsaPrivateKey.getCoefficient());
                return KeyFactory.getInstance("RSA").generatePrivate(rsaSpec);
            } catch (Exception e) {
                PrivateKeyInfo pkInfo = PrivateKeyInfo.getInstance(asn1);
                return new KeyFactorySpi().generatePrivate(pkInfo);
            }
        }
    }

    private String detectPemType(String pem) {
        if (pem == null) return null;
        Matcher m = PEM_HEADER.matcher(pem);
        return m.find() ? m.group(1).trim().toUpperCase() : null;
    }

    private byte[] parsePemContent(String pem) {
        String base64 = pem
            .replaceAll("-----BEGIN [^-]+-----", "")
            .replaceAll("-----END [^-]+-----", "")
            .replaceAll("\\s", "");
        return Base64.getDecoder().decode(base64);
    }

    /** Largest capture the settings importer will extract a keybox from. */
    private static final int MAX_CAPTURE_BYTES = 256 * 1024;
    private static final byte[] XML_MARKER = ascii("<AndroidAttestation");
    private static final byte[] XML_END = ascii("</AndroidAttestation>");
    private static final byte[] COMMENT_OPEN = ascii("<!--");
    private static final byte[] COMMENT_CLOSE = ascii("-->");
    private static final byte[] PEM_BEGIN = ascii("-----BEGIN ");

    /**
     * Reads one keybox out of a file the settings importer picked.
     * A single {@code AndroidAttestation} document is returned as that document.
     * Otherwise PEM private keys and certificates embedded in the capture are
     * assembled into one keybox. The caller still runs {@link #validate}.
     *
     * @throws IllegalArgumentException when the capture holds no usable keybox
     */
    public static String extract(byte[] capture) {
        if (capture == null || capture.length == 0) {
            throw new IllegalArgumentException("Keybox is empty");
        }
        if (capture.length > MAX_CAPTURE_BYTES) {
            throw new IllegalArgumentException("Capture is larger than 256 KiB");
        }
        try {
            final int start = findAttestationStart(capture, 0);
            if (start >= 0) {
                return extractXml(capture, start);
            }
            final List<PemBlock> blocks = pemBlocks(capture);
            if (blocks.isEmpty()) {
                throw new IllegalArgumentException("No keybox found in the capture");
            }
            return extractPem(blocks);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            final String message = e.getMessage();
            throw new IllegalArgumentException(
                    message == null || message.isEmpty() ? "Keybox verification failed" : message);
        }
    }

    private static String extractXml(byte[] capture, int start) {
        final int endTag = indexOf(capture, XML_END, start);
        if (endTag < 0) {
            throw new IllegalArgumentException("Incomplete keybox XML");
        }
        final int end = endTag + XML_END.length;
        if (findAttestationStart(capture, end) >= 0) {
            throw new IllegalArgumentException("Expected one keybox XML document");
        }
        return decodeUtf8(capture, start, end);
    }

    private static String extractPem(List<PemBlock> blocks) throws Exception {
        final List<PemBlock> keys = new ArrayList<>();
        final List<X509Certificate> certificates = new ArrayList<>();
        final CertificateFactory factory = CertificateFactory.getInstance("X.509");
        for (PemBlock block : blocks) {
            if ("CERTIFICATE".equals(block.label)) {
                final Certificate certificate = factory.generateCertificate(
                        new ByteArrayInputStream(block.der));
                if (!(certificate instanceof X509Certificate)) {
                    throw new IllegalArgumentException("Cannot decode certificate");
                }
                final X509Certificate parsed = (X509Certificate) certificate;
                if (!certificates.contains(parsed)) certificates.add(parsed);
            } else {
                keys.add(block);
            }
        }
        if (keys.isEmpty() || keys.size() > 2 || certificates.isEmpty()
                || certificates.size() > 16) {
            throw new IllegalArgumentException(
                    "PEM bundle needs 1 or 2 keys and 1 to 16 certificates");
        }
        final KeyBoxManager parser = new KeyBoxManager();
        final List<String> algorithms = new ArrayList<>();
        final List<String> privateKeys = new ArrayList<>();
        final List<List<X509Certificate>> chains = new ArrayList<>();
        final List<X509Certificate> used = new ArrayList<>();
        for (PemBlock key : keys) {
            final String algorithm = algorithmOf(key);
            final String xmlAlgorithm = "EC".equals(algorithm) ? "ecdsa" : "rsa";
            if (algorithms.contains(xmlAlgorithm)) {
                throw new IllegalArgumentException("Duplicate key algorithm in one keybox");
            }
            final PrivateKey privateKey = parser.parsePrivateKey(key.pem(), algorithm);
            final List<X509Certificate> chain = chainForKey(privateKey, algorithm, certificates);
            for (X509Certificate certificate : chain) {
                if (!used.contains(certificate)) used.add(certificate);
            }
            algorithms.add(xmlAlgorithm);
            privateKeys.add(key.pem());
            chains.add(chain);
        }
        if (used.size() != certificates.size()) {
            throw new IllegalArgumentException("PEM bundle contains unrelated certificates");
        }
        return renderKeybox(algorithms, privateKeys, chains);
    }

    private static String algorithmOf(PemBlock key) throws Exception {
        if ("EC PRIVATE KEY".equals(key.label)) return "EC";
        if ("RSA PRIVATE KEY".equals(key.label)) return "RSA";
        final String oid = PrivateKeyInfo.getInstance(key.der)
                .getPrivateKeyAlgorithm().getAlgorithm().getId();
        if ("1.2.840.113549.1.1.1".equals(oid)) return "RSA";
        if ("1.2.840.10045.2.1".equals(oid)) return "EC";
        throw new IllegalArgumentException("Unsupported private key algorithm");
    }

    /**
     * One leaf-to-root path for this key. Other certificates in the pool may belong
     * to the other key. An unused certificate is rejected by the caller.
     */
    private static List<X509Certificate> chainForKey(PrivateKey privateKey, String algorithm,
            List<X509Certificate> certificates) throws Exception {
        X509Certificate leaf = null;
        for (X509Certificate candidate : certificates) {
            if (!algorithmMatches(algorithm, candidate.getPublicKey())) continue;
            try {
                verifyPrivateKey(privateKey, candidate.getPublicKey(), algorithm);
            } catch (Exception ignored) {
                continue;
            }
            if (leaf != null) {
                throw new IllegalArgumentException(
                        "More than one certificate matches the private key");
            }
            leaf = candidate;
        }
        if (leaf == null) {
            throw new IllegalArgumentException("No certificate matches the private key");
        }
        final List<X509Certificate> chain = new ArrayList<>();
        X509Certificate current = leaf;
        while (true) {
            chain.add(current);
            if (chain.size() > 8) {
                throw new IllegalArgumentException(
                        "Private key must match one leaf with one signed path");
            }
            if (current.getIssuerX500Principal().equals(current.getSubjectX500Principal())) {
                try {
                    current.verify(current.getPublicKey());
                    break;
                } catch (Exception ignored) {
                    // Self-issued but not self-signed: keep walking.
                }
            }
            X509Certificate next = null;
            int matches = 0;
            for (X509Certificate candidate : certificates) {
                if (chain.contains(candidate)) continue;
                if (!candidate.getSubjectX500Principal()
                        .equals(current.getIssuerX500Principal())) {
                    continue;
                }
                try {
                    current.verify(candidate.getPublicKey());
                } catch (Exception ignored) {
                    continue;
                }
                matches++;
                next = candidate;
            }
            if (matches == 0) break;
            if (matches != 1) {
                throw new IllegalArgumentException(
                        "Private key must match one leaf with one signed path");
            }
            current = next;
        }
        return chain;
    }

    private static boolean algorithmMatches(String algorithm, PublicKey publicKey) {
        final String got = publicKey.getAlgorithm();
        if (algorithm.equalsIgnoreCase(got)) return true;
        return "EC".equals(algorithm) && "ECDSA".equalsIgnoreCase(got);
    }

    private static String renderKeybox(List<String> algorithms, List<String> privateKeys,
            List<List<X509Certificate>> chains) throws CertificateEncodingException {
        final StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\"?>\n<AndroidAttestation>\n");
        xml.append("  <NumberOfKeyboxes>1</NumberOfKeyboxes>\n");
        xml.append("  <Keybox DeviceID=\"offline\">\n");
        for (int i = 0; i < algorithms.size(); i++) {
            xml.append("    <Key algorithm=\"").append(algorithms.get(i)).append("\">\n");
            xml.append("      <PrivateKey format=\"pem\">\n");
            xml.append(privateKeys.get(i).trim()).append('\n');
            xml.append("      </PrivateKey>\n");
            final List<X509Certificate> chain = chains.get(i);
            xml.append("      <CertificateChain>\n        <NumberOfCertificates>");
            xml.append(chain.size()).append("</NumberOfCertificates>\n");
            for (X509Certificate certificate : chain) {
                xml.append("        <Certificate format=\"pem\">\n");
                xml.append(wrapPem("CERTIFICATE", certificate.getEncoded())).append('\n');
                xml.append("        </Certificate>\n");
            }
            xml.append("      </CertificateChain>\n    </Key>\n");
        }
        xml.append("  </Keybox>\n</AndroidAttestation>\n");
        return xml.toString();
    }

    private static final class PemBlock {
        final String label;
        final byte[] der;

        PemBlock(String label, byte[] der) {
            this.label = label;
            this.der = der;
        }

        String pem() {
            return wrapPem(label, der);
        }
    }

    private static List<PemBlock> pemBlocks(byte[] bytes) {
        final List<PemBlock> blocks = new ArrayList<>();
        int offset = 0;
        while (true) {
            final int start = indexOf(bytes, PEM_BEGIN, offset);
            if (start < 0) break;
            final int labelStart = start + PEM_BEGIN.length;
            final int labelEnd = indexOf(bytes, ascii("-----"), labelStart);
            if (labelEnd < 0) {
                throw new IllegalArgumentException("Incomplete PEM header");
            }
            final String label = ascii(bytes, labelStart, labelEnd);
            if (!"CERTIFICATE".equals(label) && !"PRIVATE KEY".equals(label)
                    && !"EC PRIVATE KEY".equals(label) && !"RSA PRIVATE KEY".equals(label)) {
                throw new IllegalArgumentException("Unsupported PEM block type");
            }
            final int bodyStart = labelEnd + 5;
            final byte[] endMarker = ascii("-----END " + label + "-----");
            final int end = indexOf(bytes, endMarker, bodyStart);
            if (end < 0) {
                throw new IllegalArgumentException("Incomplete PEM block");
            }
            blocks.add(new PemBlock(label, decodePemBody(bytes, bodyStart, end)));
            if (blocks.size() > 128) {
                throw new IllegalArgumentException("Too many PEM blocks");
            }
            offset = end + endMarker.length;
        }
        return blocks;
    }

    private static byte[] decodePemBody(byte[] bytes, int start, int end) {
        final ByteArrayOutputStream clean = new ByteArrayOutputStream();
        for (int i = start; i < end; i++) {
            final byte value = bytes[i];
            if (value == ' ' || value == '\t' || value == '\n' || value == '\r') continue;
            clean.write(value);
        }
        try {
            return Base64.getDecoder().decode(clean.toByteArray());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid PEM base64");
        }
    }

    private static String wrapPem(String label, byte[] der) {
        final String encoded = Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(der);
        return "-----BEGIN " + label + "-----\n" + encoded + "\n-----END " + label + "-----";
    }

    private static int findAttestationStart(byte[] bytes, int from) {
        int offset = from;
        while (offset >= 0 && offset < bytes.length) {
            final int next = indexOf(bytes, ascii("<"), offset);
            if (next < 0) return -1;
            if (startsWith(bytes, next, COMMENT_OPEN)) {
                final int close = indexOf(bytes, COMMENT_CLOSE, next + COMMENT_OPEN.length);
                if (close < 0) return -1;
                offset = close + COMMENT_CLOSE.length;
                continue;
            }
            if (startsWith(bytes, next, XML_MARKER)) {
                final int after = next + XML_MARKER.length;
                if (after < bytes.length) {
                    final byte mark = bytes[after];
                    if (mark == '>' || mark == '/' || mark == ' ' || mark == '\t'
                            || mark == '\r' || mark == '\n') {
                        return next;
                    }
                }
            }
            offset = next + 1;
        }
        return -1;
    }

    private static String decodeUtf8(byte[] bytes, int start, int end) {
        final CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(bytes, start, end - start)).toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Keybox XML is not UTF-8");
        }
    }

    private static byte[] ascii(String value) {
        return value.getBytes(StandardCharsets.US_ASCII);
    }

    private static String ascii(byte[] bytes, int start, int end) {
        for (int i = start; i < end; i++) {
            if (bytes[i] < 0x20 || bytes[i] > 0x7e) {
                throw new IllegalArgumentException("Invalid PEM label");
            }
        }
        return new String(bytes, start, end - start, StandardCharsets.US_ASCII);
    }

    private static boolean startsWith(byte[] bytes, int offset, byte[] prefix) {
        if (offset < 0 || offset + prefix.length > bytes.length) return false;
        for (int i = 0; i < prefix.length; i++) {
            if (bytes[offset + i] != prefix[i]) return false;
        }
        return true;
    }

    private static int indexOf(byte[] bytes, byte[] needle, int from) {
        if (needle.length == 0 || from < 0) return -1;
        final int last = bytes.length - needle.length;
        for (int i = from; i <= last; i++) {
            boolean match = true;
            for (int j = 0; j < needle.length; j++) {
                if (bytes[i + j] != needle[j]) {
                    match = false;
                    break;
                }
            }
            if (match) return i;
        }
        return -1;
    }

    public static String sanitizeXml(String content) {
        content = content.trim();
        String[] boms = {"\uFEFF", "\uFFFE", "\u0000\uFEFF"};
        for (String bom : boms) {
            if (content.startsWith(bom)) {
                content = content.substring(bom.length());
            }
        }
        // Zero-width characters are invisible, survive copy and paste, and are used to
        // watermark keyboxes. They break PEM decoding and strict parsers.
        content = ZERO_WIDTH.matcher(content).replaceAll("");
        content = XML_COMMENT.matcher(content).replaceAll("");
        return content.trim();
    }
}
