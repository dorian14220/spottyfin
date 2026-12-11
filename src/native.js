import { registerPlugin } from "@capacitor/core";
import { MediaSession } from "@jofr/capacitor-media-session";
import { Browser } from "@capacitor/browser";
import { LocalNotifications } from "@capacitor/local-notifications";
import { App } from "@capacitor/app";
const AutoBridge = registerPlugin("AutoBridge");
window.Native = { MediaSession, Browser, LocalNotifications, App, AutoBridge };
