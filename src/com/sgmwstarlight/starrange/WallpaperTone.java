package com.sgmwstarlight.starrange;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;
import java.util.function.IntConsumer;

/** Read only the active wallpaper's status bar preference from the F511C Theme Store SDK. */
final class WallpaperTone implements ServiceConnection {
    private static final String PACKAGE = "com.sgmw.themestore";
    private static final String NS = PACKAGE + ".main.wallpaper.";
    private final Handler main, io;
    private final Context context;
    private final IntConsumer changed;
    private final IBinder current = callback("IMineWallpaperCallback");
    private final IBinder list = callback("IMineWallpaperListChangeListener");
    private final IBinder switched = callback("IWallpaperSwitchChangeListener");
    private IBinder service;
    private boolean bound, closed;

    WallpaperTone(Context c, Handler main, Handler io, IntConsumer changed) {
        context = c;
        this.main = main;
        this.io = io;
        this.changed = changed;
    }

    void bind() {
        if (closed || bound) return;
        Intent i = new Intent("sgmw.wallpapersdk").setClassName(PACKAGE, NS + "WallpaperSdkService");
        try {
            bound = context.bindService(i, this, Context.BIND_AUTO_CREATE);
        } catch (RuntimeException e) {
            Log.w("StarRange", "Cannot read wallpaper preference", e);
        }
        if (!bound) main.postDelayed(this::bind, 30000);
    }

    private IBinder callback(String name) {
        String descriptor = NS + name;
        return new Binder() {
            @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                    throws RemoteException {
                if (code == INTERFACE_TRANSACTION) {
                    if (reply != null) reply.writeString(descriptor);
                    return true;
                }
                if (code != FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags);
                data.enforceInterface(descriptor);
                try {
                    // Typed list: size, presence, then the first (active) WallpaperBean.
                    if (data.readInt() > 0 && data.readInt() != 0) {
                        int id = data.readInt();
                        data.readString(); data.readString(); data.readInt();
                        data.readString(); data.readString(); data.readLong();
                        int mode = data.readInt();
                        int tone = id == -999 || (mode != 0 && mode != 1) ? -1 : mode;
                        main.post(() -> { if (!closed) changed.accept(tone); });
                    }
                } catch (RuntimeException e) {
                    Log.w("StarRange", "Unknown theme format", e);
                }
                if (reply != null) reply.writeNoException();
                return true;
            }
        };
    }

    private static void request(IBinder binder, int op, IBinder listener) {
        Parcel data = Parcel.obtain();
        Parcel response = op == 6 ? null : Parcel.obtain();
        try {
            if (!(NS + "IWallpaper").equals(binder.getInterfaceDescriptor())) return;
            data.writeInterfaceToken(NS + "IWallpaper");
            data.writeStrongBinder(listener);
            if (binder.transact(op, data, response, op == 6 ? IBinder.FLAG_ONEWAY : 0)
                    && response != null) response.readException();
        } catch (RemoteException | RuntimeException e) {
            Log.w("StarRange", "Theme service op " + op, e);
        } finally {
            data.recycle();
            if (response != null) response.recycle();
        }
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        if (closed) return;
        service = binder;
        io.post(() -> {
            request(binder, 19, list);
            request(binder, 22, switched);
            request(binder, 6, current);
        });
    }
    @Override public void onServiceDisconnected(ComponentName name) { service = null; }
    @Override public void onBindingDied(ComponentName name) {
        if (bound) context.unbindService(this);
        service = null;
        bound = false;
        main.postDelayed(this::bind, 3000);
    }

    void refresh() {
        IBinder b = service;
        if (b != null) io.post(() -> request(b, 6, current));
    }

    void close() {
        closed = true;
        IBinder b = service;
        if (b != null) io.post(() -> { request(b, 20, list); request(b, 23, switched); });
        if (bound) context.unbindService(this);
    }
}
