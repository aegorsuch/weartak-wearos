package com.weartak.plugin.sdk.mapoverlay.v1;

import android.os.Bundle;
import android.os.IBinder;
import com.weartak.plugin.sdk.mapoverlay.v1.IPluginMapOverlayHost;

interface IPluginMapOverlay {
    Bundle getLayout();
    Bundle createSurface(String id, IBinder hostToken, int displayId, int width, int height,
        IPluginMapOverlayHost host);
    void releaseSurface(String id);
    void pointSelected(double latitude, double longitude);
    void close();
}
