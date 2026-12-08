package de.robv.android.xposed;
import java.lang.reflect.Member;
public final class XposedBridge {
    public static XC_MethodHook.Unhook hookMethod(Member m, XC_MethodHook h) { throw new UnsupportedOperationException("compile-only"); }
    public static void log(String s) { throw new UnsupportedOperationException("compile-only"); }
}
