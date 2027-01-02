package com.android.server.wm.sandbox.apphide;

import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.util.Slog;

import com.android.internal.app.HiddenNotificationInfo;
import com.android.internal.app.IHiddenNotificationListener;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;

public class HiddenNotificationController {
    private static final String TAG = "AxSandbox.Notif";

    private final RemoteCallbackList<IHiddenNotificationListener> mListeners = new RemoteCallbackList<>();
    // The normal limits of the notification service do not apply to these
    private static final int MAX_PER_PACKAGE = 50;

    // Oldest first
    private final Map<String, HiddenNotificationInfo> mHiddenNotifications = new LinkedHashMap<>();

    private BiPredicate<String, Integer> mIsPackageHidden;

    public HiddenNotificationController() {
    }

    public void setPackageHiddenChecker(BiPredicate<String, Integer> checker) {
        mIsPackageHidden = checker;
    }

    public void registerListener(IHiddenNotificationListener listener) {
        if (listener != null) {
            mListeners.register(listener);
        }
    }

    public void unregisterListener(IHiddenNotificationListener listener) {
        if (listener != null) {
            mListeners.unregister(listener);
        }
    }

    public List<HiddenNotificationInfo> getHiddenNotifications() {
        synchronized (mHiddenNotifications) {
            return new ArrayList<>(mHiddenNotifications.values());
        }
    }

    public void onHiddenNotificationPosted(HiddenNotificationInfo info) {
        if (info == null) return;

        if (mIsPackageHidden != null && !mIsPackageHidden.test(info.packageName, info.userId)) {
            Slog.w(TAG, "Rejecting notification from non-hidden package: " + info.packageName);
            return;
        }

        synchronized (mHiddenNotifications) {
            mHiddenNotifications.remove(info.key);
            mHiddenNotifications.put(info.key, info);
            trimLocked(info.packageName, info.userId);
        }

        int count = mListeners.beginBroadcast();
        for (int i = 0; i < count; i++) {
            try {
                mListeners.getBroadcastItem(i).onHiddenNotificationPosted(info);
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed to notify hidden notification listener", e);
            }
        }
        mListeners.finishBroadcast();
    }

    public void onHiddenNotificationRemoved(String key) {
        if (key == null) return;

        synchronized (mHiddenNotifications) {
            mHiddenNotifications.remove(key);
        }

        int count = mListeners.beginBroadcast();
        for (int i = 0; i < count; i++) {
            try {
                mListeners.getBroadcastItem(i).onHiddenNotificationRemoved(key);
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed to notify hidden notification listener", e);
            }
        }
        mListeners.finishBroadcast();
    }

    private void trimLocked(String packageName, int userId) {
        int count = 0;
        for (HiddenNotificationInfo info : mHiddenNotifications.values()) {
            if (info.userId == userId && packageName.equals(info.packageName)) count++;
        }
        Iterator<HiddenNotificationInfo> it = mHiddenNotifications.values().iterator();
        while (count > MAX_PER_PACKAGE && it.hasNext()) {
            HiddenNotificationInfo info = it.next();
            if (info.userId == userId && packageName.equals(info.packageName)) {
                it.remove();
                count--;
            }
        }
    }

    public void clearNotificationsForPackage(String packageName, int userId) {
        if (packageName == null) return;

        List<String> keysToRemove = new ArrayList<>();
        synchronized (mHiddenNotifications) {
            for (Map.Entry<String, HiddenNotificationInfo> entry : mHiddenNotifications.entrySet()) {
                if (entry.getValue().userId == userId
                        && packageName.equals(entry.getValue().packageName)) {
                    keysToRemove.add(entry.getKey());
                }
            }
        }

        for (String key : keysToRemove) {
            onHiddenNotificationRemoved(key);
        }
    }
}
