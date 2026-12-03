package app.angelcord;

import com.facebook.react.bridge.BaseJavaModule;
import com.facebook.react.bridge.ReactApplicationContext;

import org.json.JSONObject;

/** Native → JavaScript: emits a DeviceEventEmitter "angelcord" event with {type, data}. */
final class Bridge {
    /** The TTIManagerModule that last carried a message from JS; its context reaches the live JS runtime. */
    private static volatile Object module;

    private Bridge() {}

    static void seen(Object m) {
        if (m != null) module = m;
    }

    static boolean emit(String type, Object data) {
        Object m = module;
        if (!(m instanceof BaseJavaModule)) return false;
        try {
            ReactApplicationContext context = ((BaseJavaModule) m).getReactApplicationContext();
            if (context == null) return false;
            JSONObject msg = new JSONObject();
            msg.put("type", type);
            msg.put("data", data);
            context.emitDeviceEvent("angelcord", msg.toString());
            return true;
        } catch (Throwable t) {
            AngelCord.log("emit " + type + ": " + t);
            return false;
        }
    }
}
