package com.sgmwstarlight.starrange;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Switch;
import android.content.res.ColorStateList;
import static com.sgmwstarlight.starrange.MileageUi.*;

/** Full activity content, sized by the car's available window below SystemUI. */
final class Dashboard extends LinearLayout {
    interface Actions {
        void closePage();
        void resumeStatistics();
        void showRecord();
        void showAccess();
        void showEnergyInfo();
    }

    static final int SUMMARY=0, ENERGY=1, SETUP=2;
    private static final String[] TITLES={"行程汇总","行程能耗","设置"};
    private static final int[] GLYPHS={ROUTE,WHEEL,SETTINGS};
    private final MileageUi ui;
    private final SharedPreferences prefs;
    private final Actions actions;
    private final SummaryPage summary;
    private final EnergyPage energyPage;
    private final LinearLayout settings, header;
    private final LinearLayout[] nav = new LinearLayout[3];
    private final TextView[] navText = new TextView[3], modes = new TextView[2], styles = new TextView[3];
    private final TextView[] positions = new TextView[2];
    private final Mark[] navMarks = new Mark[3];
    private final LinearLayout[] samples = new LinearLayout[styles.length];
    private final GaugeView[] previews = new GaugeView[2];
    private final SideGauge sidePreview;
    private final View positionRow, positionRule;
    private final TextView permissions, resume, awaitingPermission;
    private final TextView modeNotice;
    private final Runnable clearNotice=this::hideModeNotice;
    private final ScrollView settingsScroll;
    private static final int SETTING_HEIGHT=110, SETTING_INSET=50;
    private final Switch toggle;
    private int page;
    private boolean cltc;
    private Reading reading = Reading.MISSING;
    private Journey.Snapshot journeys;
    private int lastChoice = -1;

    Dashboard(Context context, SharedPreferences prefs, Actions actions, int first) {
        super(context);
        this.prefs=prefs;
        this.actions=actions;
        ui=new MileageUi(context);
        setOrientation(HORIZONTAL);

        LinearLayout rail=ui.line(true);
        rail.setPadding(28,30,28,40);
        addView(rail,lp(398,MATCH));
        LinearLayout heading=ui.line(false);
        heading.setPadding(10,0,0,0);
        Mark exit=ui.mark(BACK,ui.ink);
        exit.setPadding(14,14,14,14);
        exit.setBackground(touch(ui.night?0x1cffffff:0x90ffffff,34));
        exit.setContentDescription("返回桌面");
        exit.setOnClickListener(v -> actions.closePage());
        heading.addView(exit,lp(64,64));
        ui.gap(heading,18,1);
        heading.addView(ui.text("行程与能耗",38,ui.ink,false),lp(WRAP,MATCH));
        rail.addView(heading,lp(MATCH,78));
        ui.gap(rail,1,48);
        for(int i=0;i<nav.length;i++) {
            int target=i;
            LinearLayout option=nav[i]=ui.line(false);
            option.setPadding(30,0,10,0);
            navMarks[i]=ui.mark(GLYPHS[i],ui.icon);
            option.addView(navMarks[i],lp(34,34));
            ui.gap(option,22,1);
            navText[i]=ui.text(TITLES[i],28,ui.ink,false);
            option.addView(navText[i],lp(WRAP,MATCH));
            option.setOnClickListener(v -> switchPage(target));
            rail.addView(option,lp(MATCH,86));
            ui.gap(rail,1,12);
        }
        rail.addView(new View(context),weighted(1,0,1));
        LinearLayout author=ui.line(false);
        author.setPadding(35,0,10,0); // icon centred below the navigation icons
        author.setAlpha(0.4f);
        author.addView(ui.mark(GITHUB,ui.ink),lp(24,24));
        ui.gap(author,12,1);
        author.addView(ui.text("Echan1208",19,ui.ink,false),lp(WRAP,MATCH));
        author.setContentDescription("GitHub Echan1208");
        rail.addView(author,lp(MATCH,40));

        FrameLayout deck=new FrameLayout(context);
        addView(deck,weighted(0,MATCH,1));
        resume=ui.text("恢复里程统计",22,ui.brand,true);
        resume.setGravity(Gravity.CENTER);
        resume.setBackground(touch(ui.soft,26));
        resume.setOnClickListener(v->{
            actions.resumeStatistics();
            resume.setVisibility(GONE);
        });
        resume.setVisibility(prefs.getBoolean("enabled",true)?GONE:VISIBLE);
        energyPage=new EnergyPage(ui,prefs,actions::showEnergyInfo);
        energyPage.setPadding(40,26,44,28);
        summary=new SummaryPage(ui,charge->{
            energyPage.select(charge);
            switchPage(ENERGY);
        },resume);
        summary.setPadding(40,26,44,28);
        deck.addView(summary,new FrameLayout.LayoutParams(MATCH,MATCH));
        deck.addView(energyPage,new FrameLayout.LayoutParams(MATCH,MATCH));

        header=ui.line(true);
        header.setPadding(48,20,48,32);
        deck.addView(header,new FrameLayout.LayoutParams(MATCH,MATCH));
        LinearLayout headingRight=ui.line(false);
        headingRight.setPadding(8,0,10,0);
        headingRight.addView(ui.text(TITLES[SETUP],31,ui.ink,true),weighted(0,MATCH,1));
        modeNotice=ui.text("",20,ui.brand,false);
        modeNotice.setPadding(20,0,32,0);
        modeNotice.setVisibility(GONE);
        headingRight.addView(modeNotice,lp(WRAP,54));
        permissions=ui.text("组件权限",19,ui.brand,true);
        permissions.setGravity(Gravity.CENTER);
        permissions.setBackground(touch(ui.soft,25));
        permissions.setOnClickListener(v->actions.showAccess());
        headingRight.addView(permissions,lp(154,52));
        header.addView(headingRight,lp(MATCH,88));
        ui.gap(header,1,14);
        settings=ui.line(true);
        settings.setPadding(42,10,44,10);
        settings.setBackground(round(ui.sheet,30));
        settingsScroll=new ScrollView(context);
        settingsScroll.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        settingsScroll.addView(settings,new FrameLayout.LayoutParams(MATCH,WRAP));
        header.addView(settingsScroll,weighted(MATCH,0,1));

        LinearLayout row=setting("显示组件",EYE,SETTING_HEIGHT);
        awaitingPermission=ui.text("需开启悬浮窗",19,ui.brand,true);
        awaitingPermission.setGravity(Gravity.CENTER);
        awaitingPermission.setBackground(touch(ui.soft,28));
        awaitingPermission.setOnClickListener(v->actions.showAccess());
        row.addView(awaitingPermission,lp(170,50));
        ui.gap(row,20,1);
        toggle=new Switch(context);
        toggle.setContentDescription("显示组件");
        toggle.setSwitchMinWidth(82);
        GradientDrawable track=round(0xffffffff,22);
        track.setSize(82,44);
        // The OEM Switch stretches the thumb vertically to the track height.
        // Keep the knob circular while the full row stays tappable.
        track.setPadding(5,5,5,5);
        toggle.setTrackDrawable(track);
        GradientDrawable knob=round(0xffffffff,17);
        knob.setSize(34,34);
        toggle.setThumbDrawable(new InsetDrawable(knob,0,5,0,5));
        toggle.setSplitTrack(false);
        toggle.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[0]},
                new int[]{ui.selection,ui.night?0xff556477:0xffb2bfcc}));
        toggle.setThumbTintList(ColorStateList.valueOf(0xffffffff));
        toggle.setShowText(false);
        row.addView(toggle,lp(WRAP,72));
        toggle.setOnCheckedChangeListener((button,checked)->{
            if (checked!=prefs.getBoolean("widget",true))select("widget",checked);
        });
        row.setOnClickListener(v->toggle.performClick());
        ui.rule(settings,SETTING_INSET);
        row=setting("组件显示内容",DISPLAY,SETTING_HEIGHT);
        choices(row,modes,"cltc",Reading.title(true),Reading.title(false),true);
        ui.rule(settings,SETTING_INSET);
        row=setting("组件样式",STYLE,156);
        sidePreview=new SideGauge(context,true);
        for(int i=0;i<styles.length;i++) {
            boolean pill=i==1;
            boolean side=i==2;
            if(i>0)ui.gap(row,16,1);
            LinearLayout box=samples[i]=ui.line(true);
            box.setGravity(Gravity.CENTER);
            styles[i]=ui.text(side?"侧栏样式":pill?"胶囊样式":"常规样式",19,ui.ink,true);
            box.addView(styles[i],lp(WRAP,28));
            ui.gap(box,1,9);
            if (side) {
                box.addView(sidePreview,lp(SideGauge.WIDTH,GaugeView.HEIGHT));
            } else {
                GaugeView sample=previews[i]=new GaugeView(context,false);
                sample.setCapsule(pill);
                sample.setScaleX(5f/6);
                sample.setScaleY(5f/6);
                sample.setClickable(false);
                sample.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                box.addView(sample,lp(GaugeView.WIDTH,GaugeView.HEIGHT));
            }
            box.setOnClickListener(v->{
                prefs.edit().putBoolean("sidebar",side).putBoolean("capsule",pill).apply();
                refreshChoices();
            });
            row.addView(box,lp(300,122));
        }
        positionRule=ui.rule(settings,SETTING_INSET);
        row=setting("组件位置",POSITION,SETTING_HEIGHT);
        positionRow=row;
        choices(row,positions,"coverVoice","语音右侧","覆盖语音",false);
        ui.rule(settings,SETTING_INSET);
        row=setting("查看组件学习记录",HISTORY,SETTING_HEIGHT);
        row.addView(ui.mark(MORE,ui.muted),lp(34,34));
        row.setBackground(touch(0,18));
        row.setOnClickListener(v->actions.showRecord());
        switchPage(first);
        update(Reading.MISSING,null);
    }

    /** Belongs to the window, so it also covers the area under the status bar. */
    static GradientDrawable backdrop(MileageUi ui) {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{ui.rail,ui.bg});
    }

    private LinearLayout setting(String label,int glyph,int height) {
        LinearLayout row=ui.line(false);
        row.addView(ui.mark(glyph,ui.icon),lp(30,30));
        ui.gap(row,SETTING_INSET-30,1);
        row.addView(ui.text(label,23,ui.ink,false),weighted(0,MATCH,1));
        settings.addView(row,lp(MATCH,height));
        return row;
    }

    private void choices(LinearLayout row, TextView[] buttons, String key, String a, String b, boolean firstValue) {
        LinearLayout segment=ui.line(false);
        segment.setPadding(5,5,5,5);
        segment.setBackground(round(ui.bg,19));
        row.addView(segment,lp(616,70));
        for(int i=0;i<2;i++) {
            boolean value=i==0 ? firstValue : !firstValue;
            TextView option=buttons[i]=ui.text(i==0?a:b,21,ui.ink,false);
            option.setGravity(Gravity.CENTER);
            option.setOnClickListener(v->select(key,value));
            segment.addView(option,weighted(0,MATCH,1));
        }
    }

    private void selected(TextView button, boolean active) {
        button.setSelected(active);
        button.setBackground(touch(active?ui.active:0,15));
        button.setTextColor(active?0xffffffff:ui.muted);
        button.setTypeface(active?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
    }

    int page() { return page; }

    void switchPage(int next) {
        page=next;
        summary.setVisibility(next==SUMMARY?VISIBLE:GONE);
        energyPage.setVisibility(next==ENERGY?VISIBLE:GONE);
        header.setVisibility(next==SETUP?VISIBLE:GONE);
        if (next!=SETUP) hideModeNotice();
        for(int i=0;i<nav.length;i++) {
            boolean active=i==next;
            nav[i].setSelected(active);
            nav[i].setBackground(touch(active?ui.pick:0,18));
            navMarks[i].tint(active?ui.ink:ui.icon);
        }
        refreshChoices();
        update(reading,journeys);
    }

    private void select(String key,boolean value) {
        prefs.edit().putBoolean(key,value).apply();
        refreshChoices();
        if ("cltc".equals(key)) {
            modeNotice.removeCallbacks(clearNotice);
            modeNotice.setText(Reading.message(value));
            modeNotice.setVisibility(VISIBLE);
            modeNotice.announceForAccessibility(modeNotice.getText());
            modeNotice.postDelayed(clearNotice,5000);
        }
        if (key.equals("widget") && value && !android.provider.Settings.canDrawOverlays(getContext()))
            actions.showAccess();
    }

    private void hideModeNotice() {
        modeNotice.removeCallbacks(clearNotice);
        modeNotice.setVisibility(GONE);
    }

    @Override protected void onDetachedFromWindow() {
        hideModeNotice();
        super.onDetachedFromWindow();
    }

    void refreshChoices() {
        boolean widget=prefs.getBoolean("widget",true);
        updateAccess(widget);
        cltc=prefs.getBoolean("cltc",false);
        boolean capsule=prefs.getBoolean("capsule",false);
        boolean sidebar=prefs.getBoolean("sidebar",false);
        boolean cover=prefs.getBoolean("coverVoice",false);
        int key=(widget?1:0)|(cltc?2:0)|(capsule?4:0)|(cover?8:0)|(sidebar?16:0);
        if(key==lastChoice) return;
        lastChoice=key;
        toggle.setChecked(widget);
        positionRow.setVisibility(sidebar?GONE:VISIBLE);
        positionRule.setVisibility(sidebar?GONE:VISIBLE);
        for(int i=0;i<2;i++) {
            selected(modes[i],(i==0)==cltc);
            selected(positions[i],(i==1)==cover);
            previews[i].setSolidBackground(cover);
            previews[i].update(reading,ui.night,cltc);
        }
        sidePreview.update(reading,ui.night,cltc);
        for(int i=0;i<styles.length;i++) {
            boolean chosen=i==(sidebar?2:capsule?1:0);
            GradientDrawable panel=round(chosen?ui.soft:ui.bg,20);
            if(chosen) panel.setStroke(2,ui.selection);
            samples[i].setSelected(chosen);
            samples[i].setBackground(panel);
            styles[i].setTextColor(chosen?ui.brand:ui.muted);
        }
    }

    private void updateAccess(boolean widget) {
        boolean missing=page==SETUP && widget && !android.provider.Settings.canDrawOverlays(getContext());
        awaitingPermission.setVisibility(missing?VISIBLE:GONE);
    }

    void update(Reading r, Journey.Snapshot next) {
        reading=r;
        journeys=next;
        if(page==SUMMARY) summary.update(r,journeys);
        else if(page==ENERGY) energyPage.update(journeys);
        if(page==SETUP) {
            updateAccess(toggle.isChecked());
            for(GaugeView sample:previews)sample.update(r,ui.night,cltc);
            sidePreview.update(r,ui.night,cltc);
        }
    }
}
