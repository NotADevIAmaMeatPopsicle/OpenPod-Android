package org.openpod.remote;

import android.app.Application;
import android.content.Intent;

public class OpenPodRemoteApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        startService(new Intent(this, OpenPodRemoteService.class));
    }
}
