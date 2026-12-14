package dev.jdtech.mpv;

import android.content.Context;
import android.view.Surface;

import java.util.ArrayList;
import java.util.List;

/**
 * Previewarr's copy of libmpv's (dev.jdtech.mpv:libmpv 0.5.1, MIT, from mpv-android) one Java class. Same package,
 * names and members, because mpv's native code is bound to exactly these. The only change: the native libraries
 * come from the mpv plugin's package (MpvLibs.loadPlugin), not this app's own, as Previewarr doesn't carry them.
 * Viewarr and Previewarr Mobile use libmpv's own class. Keep in step with libmpv when it's updated.
 */
@SuppressWarnings({"unused", "WeakerAccess"})
public class MPVLib {

    static {
        io.github.petebutty.viewarr.ui.media.MpvLibs.INSTANCE.loadPlugin();
    }

    public static native void create(Context appctx);
    public static native void init();
    public static native void destroy();
    public static native void attachSurface(Surface surface);
    public static native void detachSurface();

    public static native void command(String[] cmd);

    public static native int setOptionString(String name, String value);

    public static native Integer getPropertyInt(String property);
    public static native void setPropertyInt(String property, Integer value);
    public static native Double getPropertyDouble(String property);
    public static native void setPropertyDouble(String property, Double value);
    public static native Boolean getPropertyBoolean(String property);
    public static native void setPropertyBoolean(String property, Boolean value);
    public static native String getPropertyString(String property);
    public static native void setPropertyString(String property, String value);

    public static native void observeProperty(String property, int format);

    private static final List<EventObserver> observers = new ArrayList<>();

    public static void addObserver(EventObserver o) {
        synchronized (observers) { observers.add(o); }
    }

    public static void removeObserver(EventObserver o) {
        synchronized (observers) { observers.remove(o); }
    }

    public static void eventProperty(String property, long value) {
        synchronized (observers) { for (EventObserver o : observers) o.eventProperty(property, value); }
    }

    public static void eventProperty(String property, double value) {
        synchronized (observers) { for (EventObserver o : observers) o.eventProperty(property, value); }
    }

    public static void eventProperty(String property, boolean value) {
        synchronized (observers) { for (EventObserver o : observers) o.eventProperty(property, value); }
    }

    public static void eventProperty(String property, String value) {
        synchronized (observers) { for (EventObserver o : observers) o.eventProperty(property, value); }
    }

    public static void eventProperty(String property) {
        synchronized (observers) { for (EventObserver o : observers) o.eventProperty(property); }
    }

    public static void event(int eventId) {
        synchronized (observers) { for (EventObserver o : observers) o.event(eventId); }
    }

    private static final List<LogObserver> log_observers = new ArrayList<>();

    public static void addLogObserver(LogObserver o) {
        synchronized (log_observers) { log_observers.add(o); }
    }

    public static void removeLogObserver(LogObserver o) {
        synchronized (log_observers) { log_observers.remove(o); }
    }

    public static void logMessage(String prefix, int level, String text) {
        synchronized (log_observers) { for (LogObserver o : log_observers) o.logMessage(prefix, level, text); }
    }

    public interface EventObserver {
        void eventProperty(String property);
        void eventProperty(String property, long value);
        void eventProperty(String property, double value);
        void eventProperty(String property, boolean value);
        void eventProperty(String property, String value);
        void event(int eventId);
    }

    public interface LogObserver {
        void logMessage(String prefix, int level, String text);
    }

    public @interface Format {}
    public static final int MPV_FORMAT_NONE = 0;
    public static final int MPV_FORMAT_STRING = 1;
    public static final int MPV_FORMAT_OSD_STRING = 2;
    public static final int MPV_FORMAT_FLAG = 3;
    public static final int MPV_FORMAT_INT64 = 4;
    public static final int MPV_FORMAT_DOUBLE = 5;
    public static final int MPV_FORMAT_NODE = 6;
    public static final int MPV_FORMAT_NODE_ARRAY = 7;
    public static final int MPV_FORMAT_NODE_MAP = 8;
    public static final int MPV_FORMAT_BYTE_ARRAY = 9;

    public @interface Event {}
    public static final int MPV_EVENT_NONE = 0;
    public static final int MPV_EVENT_SHUTDOWN = 1;
    public static final int MPV_EVENT_LOG_MESSAGE = 2;
    public static final int MPV_EVENT_GET_PROPERTY_REPLY = 3;
    public static final int MPV_EVENT_SET_PROPERTY_REPLY = 4;
    public static final int MPV_EVENT_COMMAND_REPLY = 5;
    public static final int MPV_EVENT_START_FILE = 6;
    public static final int MPV_EVENT_END_FILE = 7;
    public static final int MPV_EVENT_FILE_LOADED = 8;
    public static final int MPV_EVENT_CLIENT_MESSAGE = 16;
    public static final int MPV_EVENT_VIDEO_RECONFIG = 17;
    public static final int MPV_EVENT_AUDIO_RECONFIG = 18;
    public static final int MPV_EVENT_SEEK = 20;
    public static final int MPV_EVENT_PLAYBACK_RESTART = 21;
    public static final int MPV_EVENT_PROPERTY_CHANGE = 22;
    public static final int MPV_EVENT_QUEUE_OVERFLOW = 24;
    public static final int MPV_EVENT_HOOK = 25;

    public @interface LogLevel {}
    public static final int MPV_LOG_LEVEL_NONE = 0;
    public static final int MPV_LOG_LEVEL_FATAL = 10;
    public static final int MPV_LOG_LEVEL_ERROR = 20;
    public static final int MPV_LOG_LEVEL_WARN = 30;
    public static final int MPV_LOG_LEVEL_INFO = 40;
    public static final int MPV_LOG_LEVEL_V = 50;
    public static final int MPV_LOG_LEVEL_DEBUG = 60;
    public static final int MPV_LOG_LEVEL_TRACE = 70;
}
