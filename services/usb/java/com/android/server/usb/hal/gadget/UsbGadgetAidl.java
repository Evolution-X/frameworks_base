/*
 * Copyright (C) 2022 The Android Open Source Project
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
package com.android.server.usb.hal.gadget;

import static android.hardware.usb.UsbManager.GADGET_HAL_V2_0;

import static com.android.server.usb.UsbDeviceManager.logAndPrint;
import static com.android.server.usb.UsbDeviceManager.logAndPrintException;

import android.annotation.Nullable;
import android.hardware.usb.gadget.IUsbGadget;
import android.hardware.usb.gadget.IUsbGadgetCallback;
import android.hardware.usb.gadget.Status;
import android.hardware.usb.UsbManager.UsbGadgetHalVersion;
import android.os.IBinder;
import android.os.IServiceCallback;
import android.os.ServiceManager;
import android.os.RemoteException;
import android.util.Log;
import android.util.LongSparseArray;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.util.IndentingPrintWriter;
import com.android.server.usb.UsbDeviceManager;

import java.util.ArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Implements the methods to interact with AIDL USB HAL.
 */
public final class UsbGadgetAidl implements UsbGadgetHal {
    private static final String TAG = UsbGadgetAidl.class.getSimpleName();
    private static final String USB_GADGET_AIDL_SERVICE = IUsbGadget.DESCRIPTOR + "/default";
    // Proxy object for the usb gadget hal daemon.
    @GuardedBy("mGadgetProxyLock")
    private IUsbGadget mGadgetProxy;
    private final UsbDeviceManager mDeviceManager;
    public final IndentingPrintWriter mPw;
    // Mutex for all mutable shared state.
    private final Object mGadgetProxyLock = new Object();
    // Callback when the UsbDevice status is changed by the kernel.
    private UsbGadgetCallback mUsbGadgetCallback;

    public @UsbGadgetHalVersion int getGadgetHalVersion() throws RemoteException {
        synchronized (mGadgetProxyLock) {
            if (mGadgetProxy == null) {
                throw new RemoteException("IUsb not initialized yet");
            }
        }
        Slog.i(TAG, "USB Gadget HAL AIDL version: GADGET_HAL_V2_0");
        return GADGET_HAL_V2_0;
    }

    private final IServiceCallback mServiceCallback = new IServiceCallback.Stub() {
        @Override
        public void onRegistration(String name, IBinder binder) {
            setGadgetProxy(binder, null);
        }
    };

    private void connectToProxy(IndentingPrintWriter pw) {
        IBinder binder = ServiceManager.waitForService(USB_GADGET_AIDL_SERVICE);
        if (binder == null) {
            logAndPrint(Log.ERROR, pw, "connectToProxy: usb gadget hal service not found."
                    + " Did the service fail to start?");
        } else {
            setGadgetProxy(binder, pw);
        }

        // Learn about later restarts from servicemanager. Requests run on the foreground thread,
        // so they must not wait for a HAL that died and may never come back.
        try {
            ServiceManager.registerForNotifications(USB_GADGET_AIDL_SERVICE, mServiceCallback);
        } catch (RemoteException e) {
            logAndPrintException(pw, "Failed to register for usb gadget hal restarts", e);
        }
    }

    private void setGadgetProxy(IBinder binder, IndentingPrintWriter pw) {
        synchronized (mGadgetProxyLock) {
            if (mGadgetProxy != null && mGadgetProxy.asBinder() == binder) {
                return;
            }
            try {
                binder.linkToDeath(() -> onGadgetProxyDied(binder), 0);
            } catch (RemoteException e) {
                // It died already. Its next start is reported as a new registration.
                logAndPrintException(pw, "connectToProxy: usb gadget hal service died", e);
                return;
            }
            mGadgetProxy = IUsbGadget.Stub.asInterface(binder);
        }
    }

    private void onGadgetProxyDied(IBinder binder) {
        synchronized (mGadgetProxyLock) {
            // A restarted service may have replaced this one before its death was reported.
            if (mGadgetProxy == null || mGadgetProxy.asBinder() != binder) {
                return;
            }
            mGadgetProxy = null;
        }
        logAndPrint(Log.ERROR, null, "Usb Gadget AIDL hal service died");
    }

    @GuardedBy("mGadgetProxyLock")
    private IUsbGadget getGadgetProxy() throws RemoteException {
        if (mGadgetProxy == null) {
            throw new RemoteException("IUsbGadget is not available");
        }
        return mGadgetProxy;
    }

    static boolean isServicePresent(IndentingPrintWriter pw) {
        try {
            return ServiceManager.isDeclared(USB_GADGET_AIDL_SERVICE);
        } catch (NoSuchElementException e) {
            logAndPrintException(pw, "connectToProxy: usb gadget Aidl hal service not found.", e);
        }

        return false;
    }

    public UsbGadgetAidl(UsbDeviceManager deviceManager, IndentingPrintWriter pw) {
        mDeviceManager = Objects.requireNonNull(deviceManager);
        mPw = pw;
        connectToProxy(mPw);
    }

    @Override
    public void getCurrentUsbFunctions(long operationId) {
        synchronized (mGadgetProxyLock) {
            try {
                getGadgetProxy().getCurrentUsbFunctions(new UsbGadgetCallback(), operationId);
            } catch (RemoteException e) {
                logAndPrintException(mPw,
                        "RemoteException while calling getCurrentUsbFunctions"
                        + ", opID:" + operationId, e);
                return;
            }
        }
    }

    @Override
    public void getUsbSpeed(long operationId) {
        try {
            synchronized (mGadgetProxyLock) {
                getGadgetProxy().getUsbSpeed(new UsbGadgetCallback(), operationId);
            }
        } catch (RemoteException e) {
            logAndPrintException(mPw,
                    "RemoteException while calling getUsbSpeed"
                    + ", opID:" + operationId, e);
            return;
        }
    }

    @Override
    public void reset(long operationId) {
        try {
            synchronized (mGadgetProxyLock) {
                getGadgetProxy().reset(new UsbGadgetCallback(), operationId);
            }
        } catch (RemoteException e) {
            logAndPrintException(mPw,
                    "RemoteException while calling getUsbSpeed"
                    + ", opID:" + operationId, e);
            return;
        }
    }

    @Override
    public void setCurrentUsbFunctions(int mRequest, long mFunctions,
            boolean mChargingFunctions, int timeout, long operationId) {
        try {
            mUsbGadgetCallback = new UsbGadgetCallback(null, mRequest,
                                      mFunctions, mChargingFunctions);
            synchronized (mGadgetProxyLock) {
                getGadgetProxy().setCurrentUsbFunctions(mFunctions, mUsbGadgetCallback,
                        timeout, operationId);
            }
        } catch (RemoteException e) {
            logAndPrintException(mPw,
                    "RemoteException while calling setCurrentUsbFunctions: "
                    + "mRequest=" + mRequest
                    + ", mFunctions=" + mFunctions
                    + ", mChargingFunctions=" + mChargingFunctions
                    + ", timeout=" + timeout
                    + ", opID:" + operationId, e);
            return;
        }
    }

    private class UsbGadgetCallback extends IUsbGadgetCallback.Stub {
        public IndentingPrintWriter mPw;
        public int mRequest;
        public long mFunctions;
        public boolean mChargingFunctions;

        UsbGadgetCallback() {
        }

        UsbGadgetCallback(IndentingPrintWriter pw, int request, long functions,
                boolean chargingFunctions) {
            mPw = pw;
            mRequest = request;
            mFunctions = functions;
            mChargingFunctions = chargingFunctions;
        }

        @Override
        public void setCurrentUsbFunctionsCb(long functions,
                int status, long transactionId) {
            if (status == Status.SUCCESS) {
                logAndPrint(Log.INFO, mPw, "Usb setCurrentUsbFunctionsCb"
                + " ,functions:" + functions + " ,status:" + status
                + " ,transactionId:" + transactionId);
            } else {
                logAndPrint(Log.ERROR, mPw, "Usb setCurrentUsbFunctionsCb failed"
                + " ,functions:" + functions + " ,status:" + status
                + " ,transactionId:" + transactionId);
            }
            mDeviceManager.setCurrentUsbFunctionsCb(functions, status,
                    mRequest, mFunctions, mChargingFunctions);
        }

        @Override
        public void getCurrentUsbFunctionsCb(long functions,
                int status, long transactionId) {
            if (status == Status.SUCCESS || status == Status.FUNCTIONS_APPLIED) {
                logAndPrint(Log.INFO, mPw, "Usb getCurrentUsbFunctionsCb"
                + " ,functions:" + functions + " ,status:" + status
                + " ,transactionId:" + transactionId);
            } else {
                logAndPrint(Log.ERROR, mPw, "Usb getCurrentUsbFunctionsCb failed"
                + " ,functions:" + functions + " ,status:" + status
                + " ,transactionId:" + transactionId);
            }
            mDeviceManager.getCurrentUsbFunctionsCb(functions, status);
        }

        @Override
        public void getUsbSpeedCb(int speed, long transactionId) {
            logAndPrint(Log.INFO, mPw, "getUsbSpeedCb speed:"
                + speed + " ,transactionId:" + transactionId);
            mDeviceManager.getUsbSpeedCb(speed);
        }

        @Override
        public void resetCb(int status, long transactionId) {
            if (status == Status.SUCCESS) {
                logAndPrint(Log.INFO, mPw, "Usb resetCb status:"
                + status + " ,transactionId:" + transactionId);
            } else {
                logAndPrint(Log.ERROR, mPw, "Usb resetCb status"
                + status + " ,transactionId:" + transactionId);
            }
            mDeviceManager.resetCb(status);
        }

        @Override
        public String getInterfaceHash() {
            return IUsbGadgetCallback.HASH;
        }

        @Override
        public int getInterfaceVersion() {
            return IUsbGadgetCallback.VERSION;
        }
    }
}

