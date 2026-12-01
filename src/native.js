import { MediaSession } from "@jofr/capacitor-media-session";
import { Browser } from "@capacitor/browser";
import { LocalNotifications } from "@capacitor/local-notifications";
window.Native = { MediaSession, Browser, LocalNotifications };
