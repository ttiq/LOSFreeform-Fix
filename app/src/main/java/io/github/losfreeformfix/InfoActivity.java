package io.github.losfreeformfix;
import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.ScrollView;

public final class InfoActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        TextView text = new TextView(this);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        text.setPadding(pad, pad, pad, pad);
        text.setTextSize(16);
        text.setText("LOS 小窗跨应用修复\n1.0.0-alpha02（实验版）\n\n"
                + "适用：Android 16 / LOSFreeform（com.xiaochuang.freeform）。\n\n"
                + "在 LSPosed 模块列表启用本模块，仅勾选系统框架（android），重启。\n\n"
                + "全局处理已识别的 LOS 小窗跨应用启动，目标主屏幕全屏；同应用、手动小窗操作、必要系统交互不改。\n\n"
                + "诊断日志默认开启。复现问题后，打开 LSPosed → 日志 → 模块日志，搜索 LOSFreeformFix。请导出完整日志（包括 BEGIN、DISPLAYS、SKIP/ROUTE、REUSE、PARAMS、END）。无需 Termux 或 ADB。\n\n"
                + "若出现异常：禁用本模块并重启；不要同时更改原 LOS 小窗模块。\n\n"
                + "没有联网权限、后台服务或应用包名白名单。只重定向已确认的 LOS 虚拟显示器来源；不会记录完整 URI、取件码或 extras。\n\n"
                + "此版本未经实机验证，请先备份并确保 ADB/恢复途径可用。");
        scroll.addView(text); setContentView(scroll);
    }
}
