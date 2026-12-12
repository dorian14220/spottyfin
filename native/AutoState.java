package com.spottyfin.app;

/** État de lecture reçu de l'appli web, relayé à Android Auto. */
final class AutoState {
    static volatile boolean playing = false;
    static volatile boolean has = false;
    static volatile long position = 0;
    static volatile long duration = 0;
    static volatile String title = "";
    static volatile String artist = "";
    static volatile String album = "";
    static volatile String art = "";
    static volatile String artId = "";
    static volatile boolean waiting = false;
    static volatile String error = "";
    static volatile String lastBrowse = "";
    static volatile String lastError = "";
    static volatile String lastCmd = "";

    private AutoState() {}
}
