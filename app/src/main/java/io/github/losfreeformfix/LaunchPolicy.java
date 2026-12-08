package io.github.losfreeformfix;

/** Pure routing policy, shared with host-side tests. */
final class LaunchPolicy {
    static final String LOS_OWNER = "com.xiaochuang.freeform";
    static final int VIRTUAL = 5, NEW_TASK = 0x10000000, FORWARD_RESULT = 0x02000000,
            LAUNCH_ADJACENT = 0x00001000;
    static boolean isLosDisplay(int id, int type, String owner) {
        return id > 0 && type == VIRTUAL && LOS_OWNER.equals(owner);
    }
    static boolean isProtectedTarget(String target) {
        return target == null || target.isEmpty() || target.equals("android")
                || target.equals("com.android.systemui") || target.equals("com.android.intentresolver")
                || target.equals("com.google.android.intentresolver")
                || target.equals("com.android.permissioncontroller")
                || target.equals("com.google.android.permissioncontroller")
                || target.equals("com.android.documentsui") || target.equals("com.google.android.documentsui")
                || target.equals(LOS_OWNER);
    }
    static String reason(String source, String caller, String target, int displayId, int type,
                         String owner, boolean resultExpected, boolean specialLaunch, int flags) {
        if (LOS_OWNER.equals(source) || LOS_OWNER.equals(caller)) return "LOS_MANUAL";
        if (source == null || source.isEmpty()) return "UNKNOWN_SOURCE";
        if (source.equals(target)) return "SAME_APP";
        if (isProtectedTarget(target)) return "PROTECTED_TARGET";
        if (resultExpected || (flags & FORWARD_RESULT) != 0) return "ACTIVITY_RESULT";
        if (displayId == 0) return "PRIMARY_DISPLAY";
        if (displayId < 0) return "UNKNOWN_DISPLAY";
        if (!isLosDisplay(displayId,type,owner)) return "NOT_CONFIRMED_LOS_DISPLAY";
        if (specialLaunch) return "SPECIAL_LAUNCH";
        return "ROUTE";
    }
    static boolean shouldRedirect(String source,String caller,String target,int id,int type,String owner,boolean result,boolean special,int flags) {
        return "ROUTE".equals(reason(source,caller,target,id,type,owner,result,special,flags));
    }
    static int redirectFlags(int flags) { return (flags | NEW_TASK) & ~LAUNCH_ADJACENT; }
    static boolean rejectReuse(boolean sourceTask,String rootPackage,String target) {
        return sourceTask || rootPackage == null || !rootPackage.equals(target);
    }
    // Context-only source attribution is allowed only for a unique matching focused top
    // on a confirmed LOS display, and only if no other display has that caller as top.
    static boolean allowInferredSource(int matches, boolean verifiedLos, int requestedDisplay, int inferredDisplay) {
        return matches == 1 && verifiedLos && inferredDisplay > 0
                && (requestedDisplay < 0 || requestedDisplay == inferredDisplay);
    }
}
