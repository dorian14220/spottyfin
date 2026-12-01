import { MediaSession } from "@jofr/capacitor-media-session";
import { Browser } from "@capacitor/browser";
import { LocalNotifications } from "@capacitor/local-notifications";
import { App } from "@capacitor/app";
window.Native = { MediaSession, Browser, LocalNotifications, App };
