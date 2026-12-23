package com.sgmwstarlight.starrange;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Read just the F511C phone SDK's isCalling flag. No subscription to the
 *  contact, call-list or audio events carried by the same service. */
final class BluetoothCalls implements ServiceConnection {
    private static final String SDK = "com.sgmw.ipcsdk.IService";
    private static final String IS_CALLING = "BtPhoneService/BtPhoneService/isCalling";
    private static final int GET = IBinder.FIRST_CALL_TRANSACTION + 3;
    private final String client = UUID.randomUUID().toString();
    private final Context context;
    private final Handler main;
    private final Consumer<Boolean> changed;
    // Never block either the UI or the battery sampling thread on the phone app.
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> new Thread(r,"RangeCallState"));
    private IBinder service;
    private boolean bound, reading, closed, pending;
    private long next;
    private int errors;
    private String state = "off";

    BluetoothCalls(Context context, Handler main, Consumer<Boolean> changed) {
        this.context = context;
        this.main = main;
        this.changed = changed;
    }

    // Called on the main looper at the normal overlay tick and immediately
    // when the system hands the voice slot to a different card.
    void refresh(boolean urgent) {
        if (closed) return;
        long now = SystemClock.elapsedRealtime();
        if (!bound) {
            if (now < next) return;
            next = now + 30000;
            Intent request = new Intent("com.sgmw.service.bluetooth.phone").setPackage("com.sgmw.phone");
            try {
                bound = context.bindService(request, this, Context.BIND_AUTO_CREATE);
            } catch (RuntimeException unavailable) {
                bound = false;
            }
            state = bound ? "connecting" : "unavailable";
            return;
        }
        IBinder source = service;
        if (source == null || (!urgent && now < next)) return;
        if (reading) {
            pending |= urgent;
            return;
        }
        reading = true;
        io.execute(() -> {
            Boolean result = isCalling(source);
            main.post(() -> {
                reading = false;
                if (closed) return;
                if (source == service) {
                    if (result != null) {
                        errors = 0;
                        state = result ? "active" : "idle";
                        next = SystemClock.elapsedRealtime() + (result ? 450 : 1400);
                        changed.accept(result);
                    } else {
                        state = "unavailable";
                        // A failed read must not restart the same call's preview.
                        if (++errors == 3) changed.accept(false);
                        next = SystemClock.elapsedRealtime() + (errors < 3 ? 450 : 15000);
                    }
                }
                if (pending && service != null) {
                    pending = false;
                    refresh(true);
                }
            });
        });
    }

    private Boolean isCalling(IBinder phone) {
        Parcel request = Parcel.obtain(), reply = Parcel.obtain();
        try {
            if (!SDK.equals(phone.getInterfaceDescriptor())) return null;
            request.writeInterfaceToken(SDK);
            request.writeInt(1); // IService.get(Req), no arguments
            request.writeString(null);
            request.writeInt(0);
            request.writeInt(0);
            request.writeDouble(0);
            request.writeLong(0);
            request.writeString(client);
            request.writeString(IS_CALLING);
            request.writeString(null);
            request.writeString(String.class.getName());
            if (!phone.transact(GET, request, reply, 0)) return null;
            reply.readException();
            if (reply.readInt() != 1 || reply.dataAvail() < 40) return null;
            // Response scalar fields, followed by the SDK status code.
            reply.readString();
            reply.readInt();
            int value = reply.readInt();
            reply.readDouble();
            reply.readLong();
            reply.readString();
            reply.readString();
            if (reply.dataAvail() < 4 || reply.readInt() != 0 || (value != 0 && value != 1)) return null;
            return value == 1;
        } catch (RemoteException | RuntimeException unavailable) {
            return null;
        } finally {
            request.recycle();
            reply.recycle();
        }
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        if (!bound || closed) return;
        service = binder;
        refresh(true);
    }

    @Override public void onServiceDisconnected(ComponentName name) {
        if (!bound || closed) return;
        service = null;
        state = "disconnected";
        changed.accept(false);
    }

    @Override public void onBindingDied(ComponentName name) { retry(); }
    @Override public void onNullBinding(ComponentName name) { retry(); }

    private void retry() {
        stop();
        state = "unavailable";
        next = SystemClock.elapsedRealtime() + 30000;
    }

    String state() { return state; }

    void stop() {
        if (bound) context.unbindService(this);
        bound = pending = false;
        service = null;
        next = errors = 0;
        state = "off";
        changed.accept(false);
    }

    void close() {
        closed = true;
        stop();
        io.shutdownNow();
    }
}
