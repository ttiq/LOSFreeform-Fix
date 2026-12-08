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
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** API 36 only. Observe original framework decisions; never bypass BAL or permission checks. */
public final class SystemHook implements IXposedHookLoadPackage {
    private static final String TAG = "[LOSFreeformFix] ";
    private static final AtomicBoolean INSTALLED = new AtomicBoolean();
    private static final AtomicLong NEXT = new AtomicLong();
    private static final ThreadLocal<ArrayDeque<Frame>> FRAMES = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<RequestTrace>> REQUESTS = new ThreadLocal<>();
    private static long budgetStart; private static int budgetCount;
    private static long errorStart; private static int errorCount;
    private static final class Frame {
        final long id; final Object starter, record;
        Object sourceTask, delivered, reuse;
        String target="-", decision="UNDECIDED";
        boolean active, trace;
        Frame(Object s,Object r,long n) { starter=s; record=r; id=n; }
    }
    private static final class RequestTrace {
        final long id; final Object request; final String caller, target;
        boolean inner;
        RequestTrace(Object req) { request=req; id=NEXT.incrementAndGet(); caller=str(getOpt(req,"callingPackage"));
            Object ai=getOpt(req,"activityInfo"); Intent i=(Intent)getOpt(req,"intent");
            String t=str(getOpt(ai,"packageName"));
            if (t==null && i!=null) t=i.getComponent()!=null?i.getComponent().getPackageName():i.getPackage();
            target=t;
        }
    }
    private static final class DisplayState {
        Object dc, top, task; int id=-1,type=-1,uid=-1,mode=-1; String owner,name,pkg;
        boolean los(){return LaunchPolicy.isLosDisplay(id,type,owner);}
        String summary(){return "d="+id+",type="+type+",owner="+safe(owner)+",name="+safe(name)
                +",top="+safe(pkg)+",uid="+uid+",task="+taskId(task)+",mode="+mode;}
    }
    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam p) {
        if (!"android".equals(p.packageName) || !"android".equals(p.processName)
                || !INSTALLED.compareAndSet(false,true)) return;
        if (Build.VERSION.SDK_INT != 36) {log("INIT unsupported SDK="+Build.VERSION.SDK_INT);return;}
        List<XC_MethodHook.Unhook> installed=new ArrayList<>();
        try {
            Class<?> starter=Class.forName("com.android.server.wm.ActivityStarter",false,p.classLoader);
            Class<?> record=Class.forName("com.android.server.wm.ActivityRecord",false,p.classLoader);
            Class<?> task=Class.forName("com.android.server.wm.Task",false,p.classLoader);
            Class<?> fragment=Class.forName("com.android.server.wm.TaskFragment",false,p.classLoader);
            Method start=null;
            for(Method m:starter.getDeclaredMethods()) {
                Class<?>[] t=m.getParameterTypes();
                if(m.getName().equals("startActivityInner")&&m.getReturnType()==int.class&&t.length==11
                    &&t[0]==record&&t[1]==record&&t[4]==int.class&&t[5]==ActivityOptions.class
                    &&t[6]==task&&t[7]==fragment&&t[10]==int.class) {
                    if(start!=null)throw new IllegalStateException("ambiguous signature"); start=m;
                }
            }
            if(start==null)throw new NoSuchMethodException("startActivityInner");
            Method reuse=starter.getDeclaredMethod("resolveReusableTask",boolean.class);
            if(reuse.getReturnType()!=task)throw new NoSuchMethodException("resolveReusableTask");
            field(record,"packageName");field(record,"intent");field(record,"resultTo");
            field(record,"launchedFromPackage");field(record,"mLaunchRootTask");field(starter,"mRootWindowContainer");
            method(ActivityOptions.class,"setLaunchWindowingMode",int.class);
            installed.add(XposedBridge.hookMethod(reuse,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    Frame f=peek(); if(f==null||!f.trace||f.starter!=p.thisObject||p.hasThrowable())return;
                    try{
                        Object candidate=p.getResult();f.reuse=candidate;
                        if(candidate==null){trace(f,"REUSE none");return;}
                        String pkg=str(getOpt(callOpt(candidate,"getRootActivity"),"packageName"));
                        boolean reject=f.active&&LaunchPolicy.rejectReuse(candidate==f.sourceTask,pkg,f.target);
                        trace(f,"REUSE "+(reject?"reject":"keep")+" "+describeTask(candidate)+" sameSource="+(candidate==f.sourceTask));
                        if(reject){p.setResult(null);f.reuse=null;}
                    }catch(Throwable e){error(f.id,"REUSE",e);}
                }
            }));
            installed.add(XposedBridge.hookMethod(start,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    ArrayDeque<Frame> stack=FRAMES.get();if(stack==null){stack=new ArrayDeque<>();FRAMES.set(stack);}
                    RequestTrace q=request(); if(q!=null)q.inner=true;
                    Frame f=new Frame(p.thisObject,p.args[0],q!=null?q.id:NEXT.incrementAndGet());stack.push(f);
                    try{redirect(p,f);}catch(Throwable e){f.trace=true;f.decision="HOOK_EXCEPTION";error(f.id,"BEFORE",e);}
                }
                @Override protected void afterHookedMethod(MethodHookParam p){
                    ArrayDeque<Frame> stack=FRAMES.get();if(stack==null||stack.isEmpty())return;
                    Frame f=stack.pop();if(stack.isEmpty())FRAMES.remove();
                    if(!f.trace)return;
                    try{
                        Object actual=callOpt(f.record,"getTask");
                        if(actual==null)actual=callOpt(f.delivered,"getTask");
                        if(actual==null)actual=getOpt(f.starter,"mTargetTask");
                        if(actual==null)actual=f.reuse;
                        Object root=getOpt(f.starter,"mTargetRootTask");
                        String verdict="OBSERVED";
                        if(f.active){int d=number(callOpt(actual,"getDisplayId"),-1), m=number(callOpt(actual,"getWindowingMode"),-1);
                            verdict=actual==null?"UNCONFIRMED":d==0&&m==1&&actual!=f.sourceTask&&f.target.equals(str(getOpt(callOpt(actual,"getRootActivity"),"packageName")))?"FULLSCREEN_TASK":"CHECK_FINAL_TASK";}
                        trace(f,"END decision="+f.decision+" result="+(p.hasThrowable()?"exception":safe(p.getResult()))
                                +" actual={"+describeTask(actual)+"} root={"+describeTask(root)+"} sourceNow={"+describeTask(f.sourceTask)+"} verdict="+verdict);
                    }catch(Throwable e){error(f.id,"END",e);}
                }
            }));
            log("INIT 1.0.0-alpha02 core hooks installed SDK=36 release="+safe(Build.VERSION.RELEASE)+" diagnostics=on");
            // Diagnostic-only hooks are independent of core install. A missing optional method is logged.
            optional(starter,"computeLaunchParams",new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){Frame f=peek();if(f==null||!f.trace||f.starter!=p.thisObject)return;
                    Object area=getOpt(f.starter,"mPreferredTaskDisplayArea");trace(f,"PARAMS display="+number(callOpt(area,"getDisplayId"),-1)+" mode="+safe(getOpt(f.starter,"mPreferredWindowingMode"))+" flags="+hex(number(getOpt(f.starter,"mLaunchFlags"),0)));}
            },3);
            optional(starter,"deliverNewIntent",new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){Frame f=peek();if(f!=null&&f.trace&&f.starter==p.thisObject){f.delivered=p.args[0];trace(f,"DELIVER existing={"+describeTask(callOpt(f.delivered,"getTask"))+"}");}}
            },2);
            optional(starter,"executeRequest",new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    try{ArrayDeque<RequestTrace> s=REQUESTS.get();if(s==null){s=new ArrayDeque<>();REQUESTS.set(s);}s.push(new RequestTrace(p.args[0]));}
                    catch(Throwable e){error(0,"REQUEST_BEGIN",e);}
                }
                @Override protected void afterHookedMethod(MethodHookParam p){
                    ArrayDeque<RequestTrace> s=REQUESTS.get();if(s==null||s.isEmpty())return;RequestTrace q=s.pop();if(s.isEmpty())REQUESTS.remove();
                    if(!q.inner){try{List<DisplayState> displays=displays(getOpt(p.thisObject,"mRootWindowContainer"));
                        if(hasSecondary(displays)||q.target!=null&&!q.target.equals(q.caller))
                            event("#"+q.id+" REQUEST_NO_INNER caller="+safe(q.caller)+" target="+safe(q.target)+" result="+(p.hasThrowable()?"exception":safe(p.getResult()))+" displays="+describeDisplays(displays));
                    }catch(Throwable e){error(q.id,"REQUEST_END",e);}}
                }
            },1);
        }catch(Throwable e){for(XC_MethodHook.Unhook h:installed)try{h.unhook();}catch(Throwable ignored){}error(0,"INIT_DISABLED",e);}
    }
    private static void redirect(XC_MethodHook.MethodHookParam p,Frame f)throws Throwable{
        Object r=p.args[0],sourceRecord=p.args[1];if(r==null)return;
        String target=(String)get(r,"packageName"), caller=(String)get(r,"launchedFromPackage");f.target=target;
        Intent intent=(Intent)get(r,"intent"); ActivityOptions original=(ActivityOptions)p.args[5];
        String source=str(getOpt(sourceRecord,"packageName"));int sourceId=number(callOpt(sourceRecord,"getDisplayId"),-1);
        int callerId=number(callOpt(original,"getCallerDisplayId"),-1),requested=original==null?-1:original.getLaunchDisplayId();
        Object root=get(p.thisObject,"mRootWindowContainer");List<DisplayState> all=displays(root);
        f.sourceTask=callOpt(sourceRecord,"getTask");String attribution="activity";
        if(sourceRecord==null){source=caller;sourceId=callerId;attribution="callerDisplay";
            // Context start with no caller display: require exact package AND UID, unique top across all displays.
            if(sourceId<0){int uid=number(getOpt(r,"launchedFromUid"),-1),matches=0;DisplayState matched=null;
                if(source!=null&&uid>=10000)for(DisplayState d:all)if(source.equals(d.pkg)&&uid==d.uid){matches++;matched=d;}
                if(matched!=null&&LaunchPolicy.allowInferredSource(matches,matched.los(),requested,matched.id)){
                    sourceId=matched.id;f.sourceTask=matched.task;attribution="uniqueCallerTop";
                }else attribution="unresolvedCaller(matches="+matches+")";
            }
        }
        DisplayState display=find(all,sourceId);if(display==null&&sourceId>=0){Object dc=callIntOpt(root,"getDisplayContent",sourceId);if(dc!=null)display=display(dc);}
        boolean resultExpected=get(r,"resultTo")!=null;int flags=intent==null?0:intent.getFlags();
        boolean anchored=getOpt(sourceRecord,"mLaunchRootTask")!=null;
        // Log all starts while a secondary display exists, plus any attributed cross-app/unknown start.
        f.trace=hasSecondary(all)||sourceId>0||callerId>0||requested>0||target!=null&&!target.equals(source);
        if(!f.trace)return;
        trace(f,"BEGIN source="+safe(source)+" caller="+safe(caller)+" callerUid="+safe(getOpt(r,"launchedFromUid"))
                +" target="+safe(target)+" attribution="+attribution+" sourceDisplay="+sourceId+" callerDisplay="+callerId
                +" requestedDisplay="+requested+" scheme="+safe(intent==null?null:intent.getScheme())+" flags="+hex(flags)
                +" resultTo="+resultExpected+" sourceRootAnchor="+anchored+" inTask="+describeTask(p.args[6])+" fragment="+(p.args[7]!=null)
                +" sourceTask={"+describeTask(f.sourceTask)+"} options={"+describeOptions(original)+"}");
        trace(f,"DISPLAYS "+describeDisplays(all));
        String reason=LaunchPolicy.reason(source,caller,target,sourceId,display==null?-1:display.type,display==null?null:display.owner,resultExpected,false,flags);
        if("ROUTE".equals(reason)){
            if(intent==null)reason="NO_INTENT";else if(Intent.ACTION_CHOOSER.equals(intent.getAction()))reason="CHOOSER";
            else if(p.args[2]!=null||p.args[3]!=null)reason="VOICE_SESSION";
            else if(p.args[6]!=null||p.args[7]!=null)reason="EXPLICIT_TASK_OR_FRAGMENT";
            else if(anchored)reason="SOURCE_ROOT_ANCHOR";
            else if(original!=null){String special=specialReason(original,sourceId);if(special!=null)reason=special;}
        }
        f.decision=reason;if(!"ROUTE".equals(reason)){trace(f,"SKIP reason="+reason);return;}
        ActivityOptions options=original==null?ActivityOptions.makeBasic():original;
        int oldFlags=intent.getFlags(), oldDisplay=options.getLaunchDisplayId(),oldMode=(Integer)call(options,"getLaunchWindowingMode");
        Rect oldBounds=options.getLaunchBounds();Method setMode=method(options.getClass(),"setLaunchWindowingMode",int.class);
        try{
            options.setLaunchDisplayId(0);setMode.invoke(options,1);options.setLaunchBounds(null);
            intent.setFlags(LaunchPolicy.redirectFlags(oldFlags));p.args[5]=options;f.active=true;
        }catch(Throwable failure){try{intent.setFlags(oldFlags);}catch(Throwable ignored){}
            if(original!=null){try{options.setLaunchDisplayId(oldDisplay);}catch(Throwable ignored){}try{setMode.invoke(options,oldMode);}catch(Throwable ignored){}try{options.setLaunchBounds(oldBounds);}catch(Throwable ignored){}}
            p.args[5]=original;throw failure;}
        trace(f,"ROUTE display="+sourceId+"->0 mode=1 flags="+hex(intent.getFlags()));
    }
    private static String specialReason(ActivityOptions o,int sourceId)throws Throwable{
        int d=o.getLaunchDisplayId();if(d>0&&d!=sourceId)return "OTHER_EXPLICIT_DISPLAY";
        // Essential routing selectors must be understood; optional presentation flags are probed safely.
        if((Integer)call(o,"getLaunchTaskId")!=-1)return "EXPLICIT_TASK_ID";
        if(call(o,"getLaunchRootTask")!=null)return "EXPLICIT_ROOT_TASK";
        if(call(o,"getLaunchTaskDisplayArea")!=null)return "EXPLICIT_DISPLAY_AREA";
        if((Integer)call(o,"getLaunchTaskDisplayAreaFeatureId")!=-1)return "EXPLICIT_DISPLAY_FEATURE";
        if(call(o,"getLaunchTaskFragmentToken")!=null)return "EXPLICIT_FRAGMENT";
        if(number(callOpt(o,"getLaunchWindowingMode"),-1)==2||Boolean.TRUE.equals(callOpt(o,"isLaunchIntoPip")))return "PIP";
        if(Boolean.TRUE.equals(callOpt(o,"getTaskOverlay")))return "TASK_OVERLAY";
        if(Boolean.TRUE.equals(callOpt(o,"getAvoidMoveToFront")))return "AVOID_MOVE_TO_FRONT";
        if(Boolean.TRUE.equals(callOpt(o,"getTransientLaunch")))return "TRANSIENT_LAUNCH";
        return null;
    }
    private static String describeOptions(ActivityOptions o){if(o==null)return "none";
        return "display="+o.getLaunchDisplayId()+",callerDisplay="+safe(callOpt(o,"getCallerDisplayId"))+",mode="+safe(callOpt(o,"getLaunchWindowingMode"))
            +",taskId="+safe(callOpt(o,"getLaunchTaskId"))+",root="+(callOpt(o,"getLaunchRootTask")!=null)+",area="+(callOpt(o,"getLaunchTaskDisplayArea")!=null)
            +",feature="+safe(callOpt(o,"getLaunchTaskDisplayAreaFeatureId"))+",fragment="+(callOpt(o,"getLaunchTaskFragmentToken")!=null)
            +",overlay="+safe(callOpt(o,"getTaskOverlay"))+",avoidFront="+safe(callOpt(o,"getAvoidMoveToFront"))+",transient="+safe(callOpt(o,"getTransientLaunch"));}
    private static List<DisplayState> displays(Object root){List<DisplayState> all=new ArrayList<>();int n=number(callOpt(root,"getChildCount"),0);
        for(int i=0;i<Math.min(n,32);i++){Object dc=callIntOpt(root,"getChildAt",i);if(dc!=null)all.add(display(dc));}return all;}
    private static DisplayState display(Object dc){DisplayState d=new DisplayState();d.dc=dc;d.id=number(callOpt(dc,"getDisplayId"),-1);
        Object info=callOpt(dc,"getDisplayInfo");d.type=number(getOpt(info,"type"),-1);d.owner=str(getOpt(info,"ownerPackageName"));d.name=str(getOpt(info,"name"));
        Object focused=callOpt(dc,"getFocusedRootTask");d.top=callOpt(focused,"getTopNonFinishingActivity");d.task=callOpt(d.top,"getTask");
        d.pkg=str(getOpt(d.top,"packageName"));Object ai=getOpt(d.top,"info");d.uid=number(getOpt(getOpt(ai,"applicationInfo"),"uid"),-1);d.mode=number(callOpt(d.task,"getWindowingMode"),-1);return d;}
    private static DisplayState find(List<DisplayState> all,int id){for(DisplayState d:all)if(d.id==id)return d;return null;}
    private static boolean hasSecondary(List<DisplayState> all){for(DisplayState d:all)if(d.id>0)return true;return false;}
    private static String describeDisplays(List<DisplayState> all){StringBuilder s=new StringBuilder();for(DisplayState d:all){if(s.length()>0)s.append(" | ");s.append(d.summary());}return s.length()==0?"unavailable":s.toString();}
    private static int taskId(Object t){return number(getOpt(t,"mTaskId"),-1);}
    private static String describeTask(Object t){if(t==null)return "none";return "id="+taskId(t)+",d="+number(callOpt(t,"getDisplayId"),-1)+",mode="+number(callOpt(t,"getWindowingMode"),-1)
        +",root="+safe(getOpt(callOpt(t,"getRootActivity"),"packageName"))+",top="+safe(getOpt(callOpt(t,"getTopNonFinishingActivity"),"packageName"));}
    private static Frame peek(){ArrayDeque<Frame>s=FRAMES.get();return s==null?null:s.peek();}
    private static RequestTrace request(){ArrayDeque<RequestTrace>s=REQUESTS.get();return s==null?null:s.peek();}
    private static void optional(Class<?> c,String name,XC_MethodHook h,int n){try{Method selected=null;for(Method m:c.getDeclaredMethods())if(m.getName().equals(name)&&m.getParameterCount()==n){if(selected!=null)throw new IllegalStateException("ambiguous");selected=m;}
        if(selected==null)throw new NoSuchMethodException(name);XposedBridge.hookMethod(selected,h);log("INIT optional hook="+name+" OK");}catch(Throwable e){error(0,"INIT_OPTIONAL_"+name,e);}}
    private static Field field(Class<?> c,String name)throws NoSuchFieldException{for(Class<?> k=c;k!=null;k=k.getSuperclass())try{Field f=k.getDeclaredField(name);f.setAccessible(true);return f;}catch(NoSuchFieldException ignored){}throw new NoSuchFieldException(name);}
    private static Method method(Class<?> c,String name,Class<?>...t)throws NoSuchMethodException{for(Class<?> k=c;k!=null;k=k.getSuperclass())try{Method m=k.getDeclaredMethod(name,t);m.setAccessible(true);return m;}catch(NoSuchMethodException ignored){}throw new NoSuchMethodException(name);}
    private static Object get(Object o,String n)throws Throwable{return field(o.getClass(),n).get(o);}
    private static Object call(Object o,String n)throws Throwable{return method(o.getClass(),n).invoke(o);}
    private static Object getOpt(Object o,String n){try{return o==null?null:get(o,n);}catch(Throwable ignored){return null;}}
    private static Object callOpt(Object o,String n){try{return o==null?null:call(o,n);}catch(Throwable ignored){return null;}}
    private static Object callIntOpt(Object o,String n,int i){try{return o==null?null:method(o.getClass(),n,int.class).invoke(o,i);}catch(Throwable ignored){return null;}}
    private static int number(Object o,int fallback){return o instanceof Number?((Number)o).intValue():fallback;}
    private static String str(Object o){return o instanceof String?(String)o:null;}
    private static String hex(int n){return "0x"+Integer.toHexString(n);}
    // No full Intent, URI path/query, extras, arbitrary object toString or exception message.
    private static String safe(Object o){if(o==null)return "-";if(!(o instanceof String||o instanceof Number||o instanceof Boolean))return "[object]";
        String s=String.valueOf(o).replaceAll("[^A-Za-z0-9_.: -]","_");return s.length()>96?s.substring(0,96):s;}
    private static void trace(Frame f,String s){event("#"+f.id+" "+s);}
    private static void log(String s){try{XposedBridge.log(TAG+s);}catch(Throwable ignored){}}
    // Rolling per-minute limits, not lifetime caps. No repeated disk I/O or network access.
    private static synchronized void event(String s){long now=android.os.SystemClock.elapsedRealtime();if(now-budgetStart>=60000){budgetStart=now;budgetCount=0;}
        if(budgetCount++<600)log(s);else if(budgetCount==601)log("RATE_LIMIT diagnostics resume next minute");}
    private static synchronized void error(long id,String phase,Throwable e){long now=android.os.SystemClock.elapsedRealtime();if(now-errorStart>=60000){errorStart=now;errorCount=0;}
        if(errorCount++>=30)return;Throwable root=e instanceof InvocationTargetException&&e.getCause()!=null?e.getCause():e;
        // Reflection symbol names are safe if they consist solely of Java identifiers.
        String symbol="";if(root instanceof NoSuchMethodException||root instanceof NoSuchFieldException){String m=root.getMessage();if(m!=null&&m.matches("[A-Za-z0-9_.$]+"))symbol=" symbol="+m;}
        log("#"+id+" ERROR phase="+phase+" type="+root.getClass().getSimpleName()+symbol);}
}
