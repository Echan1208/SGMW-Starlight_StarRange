package com.sgmwstarlight.starrange;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import static com.sgmwstarlight.starrange.MileageUi.*;

/** A normal full-size app window. Only the learning and permission sheets are dialogs. */
public final class MainActivity extends Activity implements Dashboard.Actions {
    static final String SHOW_MILEAGE="com.sgmwstarlight.starrange.SHOW_MILEAGE";
    private static final int OVERLAY=1, USAGE=2, BOTH=OVERLAY|USAGE;
    private static final int ASK_OVERLAY=41, ASK_USAGE=42;
    private static final String[] LEARNING = {"满电预估","已学习里程","长期综合电耗","深度放电记录",
            "剩余可用电量","额定电池容量"};
    private static final String[] UNITS = {"km","km","kWh/100km","次","kWh","kWh"};
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MileageUi.Metric[] learning = new MileageUi.Metric[LEARNING.length];
    private MileageUi ui;
    private SharedPreferences prefs;
    private Dashboard dashboard;
    private Dialog sheet;
    private boolean learningOpen, accessOpen;
    private int permissionState=-1;
    private boolean granting;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs=getSharedPreferences("settings",MODE_PRIVATE);
        Boot.startIfEnabled(this);
        if (getIntent().getBooleanExtra("start",false)) {
            finish();
            overridePendingTransition(0,0);
            return;
        }
        ui=new MileageUi(this);
        Window window=getWindow();
        // One background behind the page, the 80 px status bar and the 88 px OEM
        // shortcut strip, so neither shows as an empty band. The content keeps
        // its position below the system icons.
        window.setBackgroundDrawable(Dashboard.backdrop(ui));
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(ui.bg);
        boolean fromCard=SHOW_MILEAGE.equals(getIntent().getAction());
        dashboard=new Dashboard(this,prefs,this,fromCard || state==null?Dashboard.SUMMARY:state.getInt("page"));
        setContentView(dashboard);
        int mask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS |
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        window.getInsetsController().setSystemBarsAppearance(ui.night?0:mask,mask);
        if (!fromCard && state!=null && state.getBoolean("record")) showRecord();
        if (!fromCard && !prefs.getBoolean("accessShown",false) && prefs.getBoolean("widget",true)) {
            if (permissions()!=BOTH) showSetup();
            else prefs.edit().putBoolean("accessShown",true).apply();
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (SHOW_MILEAGE.equals(intent.getAction()) && dashboard!=null) {
            if (sheet!=null) sheet.dismiss();
            dashboard.switchPage(Dashboard.SUMMARY);
        }
    }

    @Override public void closePage() { finish(); }
    @Override public void resumeStatistics() {
        prefs.edit().putBoolean("enabled",true).apply();
        Boot.startIfEnabled(this);
    }
    @Override public void onBackPressed() {
        if (dashboard!=null && dashboard.page()!=Dashboard.SUMMARY) dashboard.switchPage(Dashboard.SUMMARY);
        else super.onBackPressed();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (dashboard!=null) state.putInt("page",dashboard.page());
        state.putBoolean("record",learningOpen);
    }

    private LinearLayout openSheet(String title, boolean record) {
        if (sheet!=null) sheet.dismiss();
        Dialog dlg=new Dialog(this);
        sheet=dlg;
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dlg.getWindow().setDimAmount(0.40f);
        LinearLayout body=ui.line(true);
        body.setBackground(round(ui.sheet,32));
        body.setPadding(40,26,40,28);
        LinearLayout head=ui.line(false);
        head.addView(ui.text(title,31,ui.ink,true),weighted(0,64,1));
        MileageUi.Mark close=ui.mark(CLOSE,ui.ink);
        close.setPadding(12,12,12,12);
        close.setBackground(touch(ui.bg,28));
        close.setContentDescription("关闭");
        close.setOnClickListener(v->dlg.dismiss());
        head.addView(close,lp(56,56));
        body.addView(head,lp(MATCH,68));
        ui.gap(body,1,12);
        dlg.setContentView(body);
        dlg.setCanceledOnTouchOutside(true);
        dlg.setOnDismissListener(d->{
            if (d==sheet) {
                learningOpen=accessOpen=false;
                sheet=null;
                java.util.Arrays.fill(learning,null);
            }
        });
        learningOpen=record;
        accessOpen=!record;
        return body;
    }

    private void showSheet() {
        sheet.show();
        sheet.getWindow().setLayout(760,WRAP);
    }

    @Override public void showRecord() {
        LinearLayout body=openSheet("组件学习记录",true);
        for(int i=0;i<learning.length;i++) {
            if(i!=0)ui.rule(body,0);
            learning[i]=ui.new Metric(LEARNING[i],UNITS[i],-1,i==0,true);
            body.addView(learning[i],lp(MATCH,72));
        }
        bindRecord(RangeService.latest);
        showSheet();
    }

    @Override public void showEnergyInfo() {
        LinearLayout body=openSheet("能耗说明",false);
        accessOpen=false;
        String[][] lines={
                {"本次行程","首次挂入 D 或 R 挡开始，换挡和停车不清零，熄火关车机后清零。"},
                {"消耗续航","这段路用掉的 CLTC 续航，与实际行驶对比可看出打了几折。"},
                {"行驶能耗","电池净用电，已扣除动能回收，不含 P 挡用电。"},
                {"空调与设备","车辆不提供这项数据，按静止时测得的功率推算。"},
                {"高于 / 低于平均","与长期平均电耗相比。"}};
        for(String[] line:lines) setupLine(body,line[0],line[1]);
        showSheet();
    }

    private void bindRecord(Reading r) {
        String[] values={r.full,r.learned,r.longRate,r.cycles,r.available,r.rated};
        for(int i=0;i<learning.length;i++)learning[i].bind(values[i]);
    }

    private int permissions() {
        return (Settings.canDrawOverlays(this)?OVERLAY:0) | (StatusContext.access(this)?USAGE:0);
    }

    // Resolve only a system settings screen. Some OEMs ship the action names
    // without an exported handler, or accept only the unscoped list intent.
    private Intent settingsPage(boolean overlay) {
        Intent intent=new Intent(overlay?Settings.ACTION_MANAGE_OVERLAY_PERMISSION:
                Settings.ACTION_USAGE_ACCESS_SETTINGS);
        for(int i=0;i<2;i++) {
            intent.setData(i==0?Uri.parse("package:"+getPackageName()):null);
            ResolveInfo target=getPackageManager().resolveActivity(intent,
                    PackageManager.MATCH_SYSTEM_ONLY|PackageManager.MATCH_DEFAULT_ONLY);
            if (target==null || target.activityInfo==null || !target.activityInfo.exported) continue;
            String required=target.activityInfo.permission;
            if (required!=null && checkSelfPermission(required)!=PackageManager.PERMISSION_GRANTED) continue;
            return intent.setClassName(target.activityInfo.packageName,target.activityInfo.name);
        }
        return null;
    }

    private void showSetup() {
        permissionState=permissions();
        boolean needsOverlay=(permissionState&OVERLAY)==0;
        LinearLayout body=openSheet(needsOverlay?"启用续航组件":"跟随桌面壁纸配色",false);
        if(needsOverlay) setupLine(body,"悬浮窗","在顶部状态栏或左侧快捷栏显示续航和电量。");
        if((permissionState&USAGE)==0)
            setupLine(body,"使用情况访问（可选）","识别桌面以切换图标颜色，不保存其他应用的使用记录。");
        ui.gap(body,1,10);
        TextView note=ui.text("同意后，应用会通过车机自带的调试服务为自己开启以上权限，不需要电脑。临时打开的调试服务用完即关闭。",19,ui.muted,false);
        note.setSingleLine(false);
        body.addView(note,lp(MATCH,66));
        LinearLayout actions=ui.line(false);
        TextView later=ui.text("稍后设置",21,ui.ink,true);
        later.setGravity(Gravity.CENTER);
        later.setBackground(touch(ui.bg,22));
        later.setOnClickListener(v->sheet.cancel());
        actions.addView(later,lp(240,64));
        ui.gap(actions,16,1);
        TextView agree=ui.text("同意并自动开启",21,0xffffffff,true);
        agree.setGravity(Gravity.CENTER);
        agree.setBackground(touch(ui.active,22));
        agree.setOnClickListener(v->{
            prefs.edit().putBoolean("accessShown",true).putBoolean("widget",true).apply();
            later.setVisibility(View.GONE);
            autoGrant(agree);
        });
        actions.addView(agree,weighted(0,64,1));
        body.addView(actions,lp(MATCH,76));
        sheet.setOnCancelListener(d->prefs.edit().putBoolean("accessShown",true).apply());
        showSheet();
    }

    // The owner agreed on this sheet. Ends on the usual pages when it does not work.
    private void autoGrant(TextView button) {
        if(granting) return;
        granting=true;
        button.setText("正在开启，请稍候…");
        button.setEnabled(false);
        Dialog from=sheet;
        android.content.Context app=getApplicationContext();
        new Thread(()->{
            String problem=AutoGrant.run(app);
            main.post(()->{
                granting=false;
                if(isFinishing() || isDestroyed()) return;
                boolean open=from!=null && from==sheet;
                if(problem==null) {
                    if(open) sheet.dismiss();
                    if(dashboard!=null) dashboard.refreshChoices();
                    Toast.makeText(this,"权限已开启",Toast.LENGTH_LONG).show();
                } else if(open) {
                    Toast.makeText(this,"未能自动开启："+problem,Toast.LENGTH_LONG).show();
                    sheet.dismiss();
                    continueSetup(permissions());
                }
            });
        },"AutoGrant").start();
    }

    private void setupLine(LinearLayout body,String name,String reason) {
        body.addView(ui.text(name,23,ui.ink,true),lp(MATCH,39));
        body.addView(ui.text(reason,19,ui.muted,false),lp(MATCH,38));
        ui.gap(body,1,12);
    }

    private void continueSetup(int granted) {
        if(granted==BOTH) return;
        boolean overlay=(granted&OVERLAY)==0;
        Intent intent=settingsPage(overlay);
        if(intent!=null) {
            try {
                startActivityForResult(intent,overlay?ASK_OVERLAY:ASK_USAGE);
                return;
            } catch (RuntimeException unavailable) { /* OEM blocked the settings activity. */ }
        }
        showAccess();
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request!=ASK_OVERLAY && request!=ASK_USAGE) return;
        int granted=permissions();
        if(granted==BOTH || dashboard==null || isFinishing()) return;
        if(request==ASK_OVERLAY && (granted&OVERLAY)!=0) continueSetup(granted);
        else showAccess();
    }

    @Override public void showAccess() {
        permissionState=permissions();
        LinearLayout body=openSheet("组件权限",false);
        permissionRow(body,true,(permissionState&OVERLAY)!=0);
        ui.rule(body,0);
        permissionRow(body,false,(permissionState&USAGE)!=0);
        if (permissionState!=BOTH) {
            TextView skip=ui.text("稍后设置，先查看里程",21,ui.brand,true);
            skip.setGravity(Gravity.CENTER);
            skip.setBackground(touch(ui.soft,24));
            skip.setOnClickListener(v->sheet.dismiss());
            TextView auto=ui.text("自动开启",21,0xffffffff,true);
            auto.setGravity(Gravity.CENTER);
            auto.setBackground(touch(ui.active,24));
            auto.setOnClickListener(v->autoGrant(auto));
            LinearLayout actions=ui.line(false);
            actions.addView(skip,weighted(0,62,1));
            ui.gap(actions,16,1);
            actions.addView(auto,weighted(0,62,1));
            ui.gap(body,1,12);
            body.addView(actions,lp(MATCH,62));
        }
        showSheet();
    }

    private void permissionRow(LinearLayout body,boolean overlay,boolean granted) {
        LinearLayout row=ui.line(false);
        LinearLayout labels=ui.line(true);
        String name=overlay?"悬浮窗":"使用情况访问";
        labels.addView(ui.text(name,24,ui.ink,true),lp(MATCH,38));
        labels.addView(ui.text(overlay?"在顶部状态栏或左侧快捷栏显示续航组件":"可选，用于识别桌面并跟随壁纸配色",
                19,ui.muted,false),lp(MATCH,34));
        row.addView(labels,weighted(0,WRAP,1));
        Intent intent=granted?null:settingsPage(overlay);
        boolean supported=intent!=null;
        TextView action=ui.text(granted?"已开启":supported?"前往设置":"授权方法",21,ui.brand,true);
        action.setGravity(Gravity.CENTER);
        if(!granted) {
            action.setBackground(touch(ui.soft,24));
            action.setOnClickListener(v->{
                if(supported) {
                    try {startActivity(intent); return;}
                    catch (RuntimeException ignored) { /* No public settings activity. */ }
                }
                showGuide(overlay,name);
            });
        }
        row.addView(action,lp(150,60));
        body.addView(row,lp(MATCH,116));
    }

    private void showGuide(boolean overlay,String name) {
        LinearLayout body=openSheet("开启"+name,false);
        TextView hint=ui.text("",21,ui.ink,false);
        hint.setSingleLine(false);
        hint.setText("自动开启未成功时使用。请停车后用已获车主授权的手机或电脑连接 ADB。若已进入 shell，只需输入 appops 开头的部分。");
        hint.setLineSpacing(6,1);
        body.addView(hint,lp(MATCH,110));
        TextView command=ui.text("",20,ui.ink,false);
        command.setSingleLine(false);
        command.setTypeface(android.graphics.Typeface.MONOSPACE);
        command.setText("adb shell appops set "+getPackageName()+" "+
                (overlay?"SYSTEM_ALERT_WINDOW":"GET_USAGE_STATS")+" allow");
        command.setTextIsSelectable(true);
        command.setBackground(round(ui.bg,18));
        command.setPadding(22,12,22,12);
        body.addView(command,lp(MATCH,100));
        ui.gap(body,1,20);
        TextView back=ui.text("重新检查",22,ui.brand,true);
        back.setGravity(Gravity.CENTER);
        back.setBackground(touch(ui.soft,24));
        back.setOnClickListener(v->showAccess());
        body.addView(back,lp(MATCH,60));
        showSheet();
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener preferences =
            (p,key)->{ if(dashboard!=null) dashboard.refreshChoices(); };

    private final Runnable refresh=new Runnable() {
        @Override public void run() {
            if(dashboard==null || isFinishing()) return;
            Reading r=RangeService.latest;
            dashboard.update(r,RangeService.journeys);
            if(learningOpen)bindRecord(r);
            if(accessOpen && !granting && permissions()!=permissionState)showAccess();
            main.postDelayed(this,1000);
        }
    };

    @Override protected void onResume(){
        super.onResume();
        if(dashboard!=null) {
            prefs.registerOnSharedPreferenceChangeListener(preferences);
            dashboard.refreshChoices();
            RangeService.watched=true;
            refresh.run();
        }
    }
    @Override protected void onPause(){
        RangeService.watched=false;
        main.removeCallbacks(refresh);
        prefs.unregisterOnSharedPreferenceChangeListener(preferences);
        super.onPause();
    }
    @Override protected void onDestroy() {
        if(sheet!=null)sheet.dismiss();
        super.onDestroy();
    }
}
