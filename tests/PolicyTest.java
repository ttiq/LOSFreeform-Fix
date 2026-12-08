package io.github.losfreeformfix;
public final class PolicyTest {
    private static int count;
    private static void expect(boolean expected, boolean actual, String name) {
        if (expected != actual) throw new AssertionError(name + ": " + actual);
        count++;
    }
    private static boolean route(String source, String caller, String target, int id, int type, String owner, boolean result, boolean special, int flags) {
        return LaunchPolicy.shouldRedirect(source,caller,target,id,type,owner,result,special,flags);
    }
    public static void main(String[] args) {
        String los = LaunchPolicy.LOS_OWNER, browser="com.example.browser", drive="com.example.drive";
        expect(true, route(browser,browser,drive,7,5,los,false,false,0), "cross app");
        expect(true, route(browser,browser,"com.android.settings",7,5,los,false,false,0), "settings as independent app");
        expect(false, route(browser,browser,browser,7,5,los,false,false,0), "same app");
        expect(false, route(browser,browser,drive,0,5,los,false,false,0), "primary screen");
        expect(false, route(browser,browser,drive,7,5,"other.owner",false,false,0), "unrelated virtual display");
        expect(false, route(browser,browser,drive,7,2,los,false,false,0), "physical screen");
        expect(false, route(browser,los,drive,7,5,los,false,false,0), "manual LOS launch");
        expect(false, route(los,los,drive,7,5,los,false,false,0), "LOS source");
        expect(false, route(browser,browser,drive,7,5,los,true,false,0), "activity result");
        expect(false, route(browser,browser,drive,7,5,los,false,true,0), "explicit task");
        expect(false, route(browser,browser,drive,7,5,los,false,false,LaunchPolicy.FORWARD_RESULT), "forward result");
        expect(false, route(browser,browser,"android",7,5,los,false,false,0), "system resolver");
        expect(false, route(browser,browser,"com.android.documentsui",7,5,los,false,false,0), "documents");
        expect(false, route(null,browser,drive,7,5,los,false,false,0), "unknown source");
        expect(false, route(browser,browser,drive,7,5,null,false,false,0), "unknown display owner");
        expect(true, LaunchPolicy.rejectReuse(true,drive,drive), "source task never reused");
        expect(true, LaunchPolicy.rejectReuse(false,browser,drive), "unrelated root");
        expect(false, LaunchPolicy.rejectReuse(false,drive,drive), "target task reused");
        int orig = 0x00000001 | LaunchPolicy.LAUNCH_ADJACENT;
        int flags=LaunchPolicy.redirectFlags(orig);
        expect(true, (flags & LaunchPolicy.NEW_TASK) != 0, "new task");
        expect(true, (flags & 1) != 0, "preserve URI permission flag");
        expect(false, (flags & LaunchPolicy.LAUNCH_ADJACENT) != 0, "adjacent removed");
        expect(false, (flags & 0x08008000) != 0, "no MULTIPLE_TASK or CLEAR_TASK added");
        expect(true, "SAME_APP".equals(LaunchPolicy.reason(browser,browser,browser,7,5,los,false,false,0)), "same-app reason");
        expect(true, "NOT_CONFIRMED_LOS_DISPLAY".equals(LaunchPolicy.reason(browser,browser,drive,7,5,"other.owner",false,false,0)), "unknown-owner reason");
        expect(true, "ACTIVITY_RESULT".equals(LaunchPolicy.reason(browser,browser,drive,7,5,los,true,false,0)), "result reason");
        expect(true, "UNKNOWN_DISPLAY".equals(LaunchPolicy.reason(browser,browser,drive,-1,5,los,false,false,0)), "unknown display reason");
        expect(true, LaunchPolicy.allowInferredSource(1,true,-1,7), "unique caller top");
        expect(true, LaunchPolicy.allowInferredSource(1,true,7,7), "same explicit display");
        expect(false, LaunchPolicy.allowInferredSource(2,true,-1,7), "ambiguous caller top");
        expect(false, LaunchPolicy.allowInferredSource(1,false,-1,7), "unknown display owner");
        expect(false, LaunchPolicy.allowInferredSource(1,true,0,7), "explicit primary display");
        expect(false, LaunchPolicy.allowInferredSource(1,true,8,7), "explicit other display");
        expect(false, LaunchPolicy.allowInferredSource(0,true,-1,7), "no caller match");
        System.out.println("PASS: " + count + " policy assertions");
    }
}
