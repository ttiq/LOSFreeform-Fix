package de.robv.android.xposed;
public abstract class XC_MethodHook {
    public XC_MethodHook() {}
    protected void beforeHookedMethod(MethodHookParam p) throws Throwable {}
    protected void afterHookedMethod(MethodHookParam p) throws Throwable {}
    public static final class MethodHookParam {
        public Object thisObject;
        public Object[] args;
        public Object getResult() { throw new UnsupportedOperationException("compile-only"); }
        public void setResult(Object o) { throw new UnsupportedOperationException("compile-only"); }
        public boolean hasThrowable() { throw new UnsupportedOperationException("compile-only"); }
    }
    public final class Unhook { public void unhook() { throw new UnsupportedOperationException("compile-only"); } }
}
