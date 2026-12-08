package io.github.losfreeformfix;

import android.app.ActivityOptions;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Build;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Experimental Android 16 system_server hook; no permission/BAL checks are bypassed. */
public final class SystemHook implements IXposedHookLoadPackage {
    private static final String TAG = "[LOSFreeformFix] ";
    private static final AtomicBoolean INSTALLED = new AtomicBoolean();
    private static final AtomicInteger ERRORS = new AtomicInteger();
    private static final AtomicInteger EVENTS = new AtomicInteger();
    private static final ThreadLocal<ArrayDeque<Frame>> FRAMES = new ThreadLocal<>();
    private static final class Frame {
        final Object starter;
        Object sourceTask;
        String target;
        boolean active;
        Frame(Object starter) { this.starter = starter; }
    }

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam p) {
        if (!"android".equals(p.packageName) || !"android".equals(p.processName)
                || Build.VERSION.SDK_INT != 36 || !INSTALLED.compareAndSet(false, true)) return;
        XC_MethodHook.Unhook reuse = null;
        try {
            Class<?> starter = Class.forName("com.android.server.wm.ActivityStarter", false, p.classLoader);
            Class<?> record = Class.forName("com.android.server.wm.ActivityRecord", false, p.classLoader);
            Class<?> task = Class.forName("com.android.server.wm.Task", false, p.classLoader);
            Class<?> fragment = Class.forName("com.android.server.wm.TaskFragment", false, p.classLoader);
            Method start = null;
            for (Method m : starter.getDeclaredMethods()) {
                Class<?>[] t = m.getParameterTypes();
                if (m.getName().equals("startActivityInner") && m.getReturnType() == int.class
                        && t.length == 11 && t[0] == record && t[1] == record
                        && t[4] == int.class && t[5] == ActivityOptions.class
                        && t[6] == task && t[7] == fragment && t[10] == int.class) {
                    if (start != null) throw new IllegalStateException("ambiguous start signature");
                    start = m;
                }
            }
            if (start == null) throw new NoSuchMethodException("startActivityInner");
            Method reusable = starter.getDeclaredMethod("resolveReusableTask", boolean.class);
            if (reusable.getReturnType() != task) throw new NoSuchMethodException("resolveReusableTask return");
            // Preflight fields/methods that are essential. A mismatch disables both hooks.
            field(record, "packageName"); field(record, "intent"); field(record, "resultTo");
            field(record, "launchedFromPackage"); field(record, "mLaunchRootTask");
            field(starter, "mRootWindowContainer");
            method(ActivityOptions.class, "setLaunchWindowingMode", int.class);
            reuse = XposedBridge.hookMethod(reusable, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Frame f = peek();
                        if (f == null || !f.active || f.starter != p.thisObject || p.hasThrowable()) return;
                        Object candidate = p.getResult();
                        if (candidate == null) return;
                        Object root = call(candidate, "getRootActivity");
                        String rootPackage = root == null ? null : (String) get(root, "packageName");
                        if (LaunchPolicy.rejectReuse(candidate == f.sourceTask, rootPackage, f.target)) {
                            p.setResult(null);
                            event("rejected unrelated task for " + f.target);
                        } else {
                            event("system reusable task for " + f.target + " display=" + call(candidate, "getDisplayId"));
                        }
                    } catch (Throwable e) { error("reuse", e); }
                }
            });
            XposedBridge.hookMethod(start, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    ArrayDeque<Frame> stack = FRAMES.get();
                    if (stack == null) { stack = new ArrayDeque<>(); FRAMES.set(stack); }
                    Frame f = new Frame(p.thisObject); stack.push(f);
                    try { redirect(p, f); } catch (Throwable e) { error("route", e); }
                }
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    ArrayDeque<Frame> stack = FRAMES.get();
                    if (stack == null || stack.isEmpty()) return;
                    Frame f = stack.pop();
                    if (stack.isEmpty()) FRAMES.remove();
                    if (f.active) {
                        try { event("start result for " + f.target + ": " + (p.hasThrowable() ? "exception" : p.getResult())); }
                        catch (Throwable e) { error("result", e); }
                    }
                }
            });
            XposedBridge.log(TAG + "1.0.0-alpha01 hooks installed (API 36; LOS owner only)");
        } catch (Throwable e) {
            if (reuse != null) try { reuse.unhook(); } catch (Throwable ignored) {}
            error("installation disabled", e);
        }
    }

    private static void redirect(XC_MethodHook.MethodHookParam p, Frame f) throws Throwable {
        Object targetRecord = p.args[0], sourceRecord = p.args[1];
        if (targetRecord == null || p.args[2] != null || p.args[3] != null
                || p.args[6] != null || p.args[7] != null) return;
        String target = (String) get(targetRecord, "packageName");
        String caller = (String) get(targetRecord, "launchedFromPackage");
        if (LaunchPolicy.isProtectedTarget(target) || LaunchPolicy.LOS_OWNER.equals(caller)) return;
        Intent intent = (Intent) get(targetRecord, "intent");
        if (intent == null || Intent.ACTION_CHOOSER.equals(intent.getAction())) return;
        if (get(targetRecord, "resultTo") != null || (intent.getFlags() & LaunchPolicy.FORWARD_RESULT) != 0) return;
        ActivityOptions original = (ActivityOptions) p.args[5];
        int sourceId;
        String source;
        Object sourceTask = null;
        if (sourceRecord != null) {
            source = (String) get(sourceRecord, "packageName");
            sourceId = (Integer) call(sourceRecord, "getDisplayId");
            if (sourceId <= 0 || target.equals(source)) return;
            sourceTask = call(sourceRecord, "getTask");
            // System trampoline explicitly anchored to a root task: avoid moving its parent.
            if (get(sourceRecord, "mLaunchRootTask") != null) return;
        } else {
            // Context-based launch: accept only an explicit caller-display attribution, never guess from focus.
            if (original == null) return;
            sourceId = (Integer) call(original, "getCallerDisplayId");
            source = caller;
            if (sourceId <= 0 || target.equals(source)) return;
        }
        Object root = get(p.thisObject, "mRootWindowContainer");
        Object display = callInt(root, "getDisplayContent", sourceId);
        if (display == null) return;
        Object info = call(display, "getDisplayInfo");
        if (info == null) return;
        String owner = (String) get(info, "ownerPackageName");
        int type = (Integer) get(info, "type");
        if (!LaunchPolicy.shouldRedirect(source, caller, target, sourceId, type, owner,
                false, false, intent.getFlags())) return;
        if (original != null && isSpecial(original, sourceId)) return;

        ActivityOptions options = original == null ? ActivityOptions.makeBasic() : original;
        int oldFlags = intent.getFlags();
        int oldDisplay = options.getLaunchDisplayId();
        int oldMode = (Integer) call(options, "getLaunchWindowingMode");
        Rect oldBounds = options.getLaunchBounds();
        Method setMode = method(options.getClass(), "setLaunchWindowingMode", int.class);
        try {
            options.setLaunchDisplayId(0);
            setMode.invoke(options, 1);
            options.setLaunchBounds(null);
            intent.setFlags(LaunchPolicy.redirectFlags(oldFlags));
            p.args[5] = options;
            f.sourceTask = sourceTask; f.target = target; f.active = true;
        } catch (Throwable failure) {
            // Undo partial writes before returning control to the original method.
            try { intent.setFlags(oldFlags); } catch (Throwable ignored) {}
            if (original != null) {
                try { options.setLaunchDisplayId(oldDisplay); } catch (Throwable ignored) {}
                try { setMode.invoke(options, oldMode); } catch (Throwable ignored) {}
                try { options.setLaunchBounds(oldBounds); } catch (Throwable ignored) {}
            }
            p.args[5] = original;
            throw failure;
        }
        event("route " + source + " -> " + target + "; display " + sourceId + " -> 0; fullscreen NEW_TASK");
    }

    private static boolean isSpecial(ActivityOptions o, int sourceId) throws Throwable {
        int d = o.getLaunchDisplayId();
        return (d > 0 && d != sourceId)
                || (Integer) call(o, "getLaunchTaskId") != -1
                || call(o, "getLaunchRootTask") != null
                || call(o, "getLaunchTaskDisplayArea") != null
                || (Integer) call(o, "getLaunchTaskDisplayAreaFeatureId") != -1
                || call(o, "getLaunchTaskFragmentToken") != null
                || (Integer) call(o, "getLaunchWindowingMode") == 2
                || (Boolean) call(o, "isLaunchIntoPip")
                || (Boolean) call(o, "getTaskOverlay")
                || (Boolean) call(o, "getAvoidMoveToFront")
                || (Boolean) call(o, "getTransientLaunch");
    }
    private static Frame peek() { ArrayDeque<Frame> s = FRAMES.get(); return s == null ? null : s.peek(); }
    private static Field field(Class<?> c, String name) throws NoSuchFieldException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try { Field f = k.getDeclaredField(name); f.setAccessible(true); return f; }
            catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(name);
    }
    private static Method method(Class<?> c, String name, Class<?>... types) throws NoSuchMethodException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try { Method m = k.getDeclaredMethod(name, types); m.setAccessible(true); return m; }
            catch (NoSuchMethodException ignored) {}
        }
        throw new NoSuchMethodException(name);
    }
    private static Object get(Object o, String name) throws Throwable { return field(o.getClass(), name).get(o); }
    private static Object call(Object o, String name) throws Throwable { return method(o.getClass(), name).invoke(o); }
    private static Object callInt(Object o, String name, int arg) throws Throwable { return method(o.getClass(), name, int.class).invoke(o, arg); }
    private static void event(String s) { if (EVENTS.incrementAndGet() <= 300) XposedBridge.log(TAG + s); }
    private static void error(String phase, Throwable e) {
        // Exception messages can include intent data; only log class names, never URI/extras.
        if (ERRORS.incrementAndGet() <= 20) XposedBridge.log(TAG + phase + ": " + e.getClass().getSimpleName());
    }
}
