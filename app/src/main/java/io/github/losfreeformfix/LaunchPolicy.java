package io.github.losfreeformfix;

/** Pure policy: no Android dependency; intentionally conservative on unknown sources. */
final class LaunchPolicy {
    static final String LOS_OWNER = "com.xiaochuang.freeform";
    static final int VIRTUAL = 5;
    static final int NEW_TASK = 0x10000000;
    static final int FORWARD_RESULT = 0x02000000;
    static final int LAUNCH_ADJACENT = 0x00001000;

    static boolean isLosDisplay(int id, int type, String owner) {
        return id > 0 && type == VIRTUAL && LOS_OWNER.equals(owner);
    }
    static boolean isProtectedTarget(String target) {
        return target == null || target.isEmpty() || target.equals("android")
                || target.equals("com.android.systemui")
                || target.equals("com.android.intentresolver")
                || target.equals("com.google.android.intentresolver")
                || target.equals("com.android.permissioncontroller")
                || target.equals("com.google.android.permissioncontroller")
                || target.equals("com.android.documentsui")
                || target.equals("com.google.android.documentsui")
                || target.equals(LOS_OWNER);
    }
    static boolean shouldRedirect(String source, String caller, String target, int displayId,
                                  int type, String owner, boolean resultExpected,
                                  boolean specialLaunch, int flags) {
        return isLosDisplay(displayId, type, owner)
                && source != null && !source.isEmpty() && !source.equals(target)
                && !LOS_OWNER.equals(source) && !LOS_OWNER.equals(caller)
                && !isProtectedTarget(target) && !resultExpected && !specialLaunch
                && (flags & FORWARD_RESULT) == 0;
    }
    static int redirectFlags(int flags) {
        // Keep the caller's original intent; do not add CLEAR_TASK/MULTIPLE_TASK.
        return (flags | NEW_TASK) & ~LAUNCH_ADJACENT;
    }
    static boolean rejectReuse(boolean sourceTask, String rootPackage, String target) {
        // Unknown root: do not move a potentially unrelated task.
        return sourceTask || rootPackage == null || !rootPackage.equals(target);
    }
}
