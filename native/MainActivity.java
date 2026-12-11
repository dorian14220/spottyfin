package com.spottyfin.app;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(AutoBridgePlugin.class);
        super.onCreate(savedInstanceState);
    }
}
