package com.sgmwstarlight.starrange;

import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.FileOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Render the production views off screen without changing the car or its theme. */
public class ScreenCheck extends Instrumentation {
    private boolean pagesOnly;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        pagesOnly="pages".equals(args.getString("only"));
        start();
    }

    private GaugeView view(Reading r, boolean dark, boolean card, boolean cltc) {
        GaugeView v = new GaugeView(getTargetContext(), card);
        int w = card ? GaugeView.CARD_WIDTH : GaugeView.WIDTH;
        int h = card ? GaugeView.CARD_HEIGHT : GaugeView.HEIGHT;
        v.update(r, dark, cltc);
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        if (card) verifyText(v);
        return v;
    }

    private void draw(Canvas c, int x, int y, Reading r, boolean dark, boolean card, boolean cltc) {
        c.save(); c.translate(x, y);
        view(r, dark, card, cltc).draw(c);
        c.restore();
    }

    private Reading demo(int soc) {
        return demo(soc, false);
    }

    private Reading demo(int soc, boolean charging) {
        Sample s = new Sample();
        s.time = 1797505190000L;
        s.odo = 36000;
        s.soc = soc;
        s.chargeState = charging ? 1 : 0;
        s.instrumentKm = soc == 45 ? 228 : Math.round(5.1*soc);
        RangeModel m = new RangeModel();
        m.accept(s);
        m.energy.add(50, 7.55);
        m.dailyKm = 35.8;
        m.monthlyKm = 524.1;
        m.monthlyKwh = 79.14;
        m.monthMeasured = true;
        m.hasCharge = true;
        m.installDay--;
        m.sinceKm = 271.3;
        return new Reading(m);
    }

    private static void verifyText(View v) {
        if (v.getVisibility()!=View.VISIBLE) return;
        if (v instanceof TextView) {
            TextView label=(TextView)v;
            // An off-screen tree has no ViewRootImpl to perform the normal
            // pre-draw scroll adjustment on center/right aligned single lines.
            label.onPreDraw();
            if (label.getText().length()>0 && (label.getLayout()==null ||
                    label.getLayout().getLineLeft(0) - label.getScrollX() < -1 ||
                    label.getLayout().getLineRight(0) - label.getScrollX() > label.getWidth() -
                    label.getCompoundPaddingLeft() - label.getCompoundPaddingRight() + 1))
                throw new AssertionError("Clipped text: " + label.getText());
        } else if (v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for (int i=0; i<group.getChildCount(); i++) verifyText(group.getChildAt(i));
        }
    }

    private static View control(View root,String name) {
        java.util.ArrayList<View> views=new java.util.ArrayList<>();
        root.findViewsWithText(views,name,View.FIND_VIEWS_WITH_TEXT|View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        for (View v:views) {
            if (!(name.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()) ||
                    (v instanceof TextView && name.contentEquals(((TextView)v).getText())))) continue;
            View button=null, ancestor=v;
            while (ancestor!=null && ancestor.getVisibility()==View.VISIBLE) {
                if (button==null && ancestor.isClickable()) button=ancestor;
                if (ancestor==root && button!=null) return button;
                ancestor=ancestor.getParent() instanceof View ? (View)ancestor.getParent() : null;
            }
        }
        throw new AssertionError("Missing control: "+name);
    }

    private void verifyCard(boolean dark) {
        Reading reading=demo(45);
        GaugeView card=view(reading,dark,true,false);
        int[] clicks=new int[3];
        card.setOnClickListener(v->clicks[0]++);
        card.onModeSelected(instrument->{
            clicks[instrument?1:2]++;
            card.update(reading,dark,instrument);
        });
        View cltc=control(card,Reading.title(true)), estimate=control(card,Reading.title(false));
        if(!estimate.isSelected() || cltc.isSelected() || cltc.getRight()!=estimate.getLeft())
            throw new AssertionError("Card default selection or touch bounds");
        cltc.performClick();
        if(!cltc.isSelected() || estimate.isSelected() || clicks[1]!=1 || clicks[0]!=0)
            throw new AssertionError("CLTC tap must stay in the card");
        estimate.performClick();
        if(!estimate.isSelected() || cltc.isSelected() || clicks[2]!=1 || clicks[0]!=0)
            throw new AssertionError("Estimate tap must stay in the card");
        card.performClick();
        if(clicks[0]!=1 || clicks[1]!=1 || clicks[2]!=1)
            throw new AssertionError("Card body should only open mileage");
    }

    private static void verifyChoices(Dashboard page,SharedPreferences prefs,int[] clicks) {
        control(page,"设置").performClick();
        if (page.page()!=Dashboard.SETUP) throw new AssertionError("settings navigation");
        control(page,"显示组件").performClick();
        if (prefs.getBoolean("widget",true)) throw new AssertionError("hide widget");
        control(page,"显示组件").performClick();
        if (!prefs.getBoolean("widget",false)) throw new AssertionError("show widget");
        control(page,"CLTC续航").performClick();
        control(page,"常规样式").performClick();
        if (!prefs.getBoolean("cltc",false) || prefs.getBoolean("capsule",true))
            throw new AssertionError("standard display");
        control(page,"预估续航").performClick();
        control(page,"胶囊样式").performClick();
        if (prefs.getBoolean("cltc",true) || !prefs.getBoolean("capsule",false))
            throw new AssertionError("estimated range capsule");
        View beside=control(page,"语音右侧"), cover=control(page,"覆盖语音");
        if (!beside.isSelected() || cover.isSelected()) throw new AssertionError("default beside voice");
        cover.performClick();
        if (!prefs.getBoolean("coverVoice",false) || beside.isSelected() || !cover.isSelected())
            throw new AssertionError("voice position selection");
        beside.performClick();
        if (prefs.getBoolean("coverVoice",true) || !beside.isSelected() || cover.isSelected())
            throw new AssertionError("restore voice position");
        cover.performClick();
        if (!prefs.getBoolean("capsule",false) || prefs.getBoolean("cltc",true))
            throw new AssertionError("position should not change style or mode");
        View side=control(page,"侧栏样式");
        side.performClick();
        if (!side.isSelected() || !prefs.getBoolean("sidebar",false) || !prefs.getBoolean("coverVoice",false))
            throw new AssertionError("sidebar should preserve voice preference");
        control(page,"胶囊样式").performClick();
        if (side.isSelected() || prefs.getBoolean("sidebar",true) || !control(page,"覆盖语音").isSelected())
            throw new AssertionError("restore top position");
        int access=clicks[1];
        control(page,"查看组件学习记录").performClick();
        control(page,"组件权限").performClick();
        if (clicks[0]!=1 || clicks[1]!=access+1) throw new AssertionError("dialog actions");
        control(page,"行程能耗").performClick();
        if (page.page()!=Dashboard.ENERGY) throw new AssertionError("energy navigation");
        control(page,"续航").performClick();
        if (!prefs.getBoolean("rangeChart",false)) throw new AssertionError("range chart");
        control(page,"能耗").performClick();
        if (prefs.getBoolean("rangeChart",true)) throw new AssertionError("consumption chart");
        control(page,"能耗说明").performClick();
        if (clicks[2]!=1) throw new AssertionError("energy explanation");
        control(page,"行程汇总").performClick();
        if (page.page()!=Dashboard.SUMMARY) throw new AssertionError("summary navigation");
        control(page,"自上次充电后").performClick();
        if (page.page()!=Dashboard.ENERGY || !prefs.getBoolean("sinceCharge",false))
            throw new AssertionError("since-charge card opens its energy page");
        control(page,"行程汇总").performClick();
        control(page,"本次行程").performClick();
        if (page.page()!=Dashboard.ENERGY || prefs.getBoolean("sinceCharge",true))
            throw new AssertionError("trip card opens its energy page");
    }

    private void verifySidebar() {
        int w=SideGauge.WIDTH, h=SideGauge.HEIGHT;
        SideGauge.Track track=new SideGauge.Track(getTargetContext());
        track.layout(0,0,w,h);
        Bitmap surface=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(surface);
        for (boolean dark:new boolean[]{false,true}) for (int soc:new int[]{100,56,21,20,5,4,1,0,-1}) {
            surface.eraseColor(0);
            track.update(soc,dark,false);
            track.draw(canvas);
            float fill=h*Math.max(0,soc)/100f;
            for (int x:new int[]{0,w/2,w-1}) {
                int sum=0, last=0, blurred=0;
                int alpha=surface.getPixel(x,h-1)>>>24;
                for (int y=0;y<h;y++) {
                    int a=surface.getPixel(x,y)>>>24;
                    if (a<last || (soc>0 && soc<100 && a-last>28))
                        throw new AssertionError("hard line in fade at "+soc+", row "+y);
                    if (a>0 && a<alpha) blurred++;
                    last=a;
                    sum+=a;
                }
                if (soc<=0 ? sum!=0 : alpha==0 || Math.abs((float)sum/alpha-fill)>1)
                    throw new AssertionError("sidebar fill at "+soc+" = "+sum);
                if (soc>0 && soc<100 && blurred<10) throw new AssertionError("edge not feathered");
            }
            if (soc<=0) continue;
            int pixel=surface.getPixel(w/2,h-1);
            int r=(pixel>>16)&255, g=(pixel>>8)&255, b=pixel&255;
            if (pixel>>>24==255 || !(soc>20 ? g>r && g>b : soc>=5 ? r>g && g>b+50 : r>g+60 && r>b+60))
                throw new AssertionError("sidebar color at "+soc+" = "+Integer.toHexString(pixel));
        }
        track.update(65,false,false);
        surface.eraseColor(0);
        track.paintFrame(canvas,0);
        Bitmap idle=surface.copy(Bitmap.Config.ARGB_8888,false);
        track.update(65,false,true);
        for (int time:new int[]{0,600,1200,1800,2400}) {
            surface.eraseColor(0);
            track.paintFrame(canvas,time);
            if (time==0 || time==2400) {
                if (!surface.sameAs(idle)) throw new AssertionError("sidebar pulse seam");
            } else {
                int y=Math.round(h*(1.144f-1.48f*time/2400f));
                if (surface.getPixel(w/2,y)==idle.getPixel(w/2,y)
                        || surface.getPixel(w/2,(y+h/2)%h)!=idle.getPixel(w/2,(y+h/2)%h))
                    throw new AssertionError("sidebar pulse not ascending at "+time);
            }
        }
        track.update(65,false,false);
        surface.eraseColor(0);
        track.paintFrame(canvas,1200);
        if (!surface.sameAs(idle)) throw new AssertionError("pulse after unplugging");
        idle.recycle();
        surface.recycle();
        SideGauge dial=new SideGauge(getTargetContext(),false);
        dial.layout(0,0,64,64);
        Bitmap icon=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        for (int level:new int[]{0,4,65,100}) {
            dial.update(demo(level),level<10,true);
            icon.eraseColor(0);
            dial.draw(new Canvas(icon));
            int width=0,number=0,unit=0;
            for (int x=0;x<64;x++) {
                boolean ink=false;
                for (int y=0;y<64;y++) {
                    if ((icon.getPixel(x,y)>>>24)<100) continue;
                    ink=true;
                    if (x>=22 && x<42 && y>=20 && y<=32) number++;
                    if (x>=22 && x<42 && y>=35 && y<45) unit++;
                }
                if (ink) width++;
            }
            if (width!=40 || number==0 || unit==0) throw new AssertionError("sidebar dial "+width+" "+number+" "+unit);
        }
        icon.recycle();
    }

    // Compare the real 88 x 990 rail and button at the same opacity as the car.
    // These are synthetic readings on plain backgrounds, without SystemUI.
    private void drawSidebars(Bitmap bitmap,int time) {
        runOnMainSync(() -> {
            Canvas c=new Canvas(bitmap);
            c.scale(bitmap.getWidth()/880f,bitmap.getHeight()/1120f);
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTextAlign(Paint.Align.CENTER);
            int[] levels={65,20,4};
            SideGauge.Track track=new SideGauge.Track(getTargetContext());
            track.layout(0,0,SideGauge.WIDTH,SideGauge.HEIGHT);
            SideGauge dial=new SideGauge(getTargetContext(),false);
            dial.layout(0,0,SideGauge.SIZE,SideGauge.SIZE);
            for (int i=0;i<2;i++) {
                boolean dark=i==1;
                int start=i*440, ink=dark?0xffffffff:0xff172333;
                p.setColor(dark?0xff213247:0xffe7edf4);
                c.drawRect(start,0,start+440,1120,p);
                p.setColor(ink);
                p.setTextSize(26);
                c.drawText(dark?"深色背景":"浅色背景",start+220,46,p);
                for (int j=0;j<levels.length;j++) {
                    int soc=levels[j];
                    track.update(soc,dark,time>=0);
                    dial.update(demo(soc),dark,false);
                    c.save();
                    c.translate(start+40+j*136,102);
                    p.setTextSize(23);
                    p.setColor(ink);
                    c.drawText(soc+"%",44,-17,p);
                    p.setColor(dark?0x13ffffff:0x78ffffff);
                    c.drawRect(0,0,SideGauge.WIDTH,SideGauge.HEIGHT,p);
                    c.saveLayerAlpha(0,0,SideGauge.WIDTH,SideGauge.HEIGHT,Math.round(SideGauge.TRACK_ALPHA*255));
                    track.paintFrame(c,Math.max(time,0));
                    c.restore();
                    c.translate(SideGauge.LEFT,SideGauge.TOP);
                    dial.draw(c);
                    c.restore();
                }
            }
        });
    }

    private void sidebarPreview() throws Exception {
        Bitmap bitmap=Bitmap.createBitmap(880,1120,Bitmap.Config.ARGB_8888);
        drawSidebars(bitmap,-1);
        try (FileOutputStream output=getTargetContext().openFileOutput("sidebar-levels.png",0)) {
            bitmap.compress(Bitmap.CompressFormat.PNG,100,output);
        }
        bitmap.recycle();
        Bitmap frame=Bitmap.createBitmap(660,840,Bitmap.Config.ARGB_8888);
        try (ZipOutputStream zip=new ZipOutputStream(getTargetContext().openFileOutput("sidebar-frames.zip",0))) {
            for (int t=0;t<GaugeView.PULSE_MS;t+=40) {
                drawSidebars(frame,t);
                zip.putNextEntry(new ZipEntry("frame"+t+".png"));
                frame.compress(Bitmap.CompressFormat.PNG,100,zip);
                zip.closeEntry();
            }
        }
        frame.recycle();
    }

    private void verifyIcons() {
        // Compare alpha coverage after rotating the actual raster through 180°.
        // Allow small differences in antialiasing at the rounded corners.
        int size=96;
        Bitmap bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        for (int id:new int[]{MileageUi.SETTINGS,MileageUi.EYE,MileageUi.DISPLAY,MileageUi.STYLE,MileageUi.POSITION,MileageUi.HISTORY}) {
            MileageUi.Mark mark=new MileageUi.Mark(getTargetContext(),id,0xffffffff);
            mark.layout(0,0,size,size);
            bitmap.eraseColor(0);
            mark.draw(new Canvas(bitmap));
            long coverage=0,delta=0;
            for(int y=0;y<size;y++) for(int x=0;x<size;x++) {
                int a=bitmap.getPixel(x,y)>>>24;
                coverage+=a;
                delta+=Math.abs(a-(bitmap.getPixel(size-1-x,size-1-y)>>>24));
            }
            if (coverage==0 || delta>coverage*.035) throw new AssertionError("Asymmetric settings icon "+id);
        }
        bitmap.recycle();
    }

    private void verifySolidPills(boolean dark) {
        int w=GaugeView.WIDTH, h=GaugeView.HEIGHT;
        Bitmap surface=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        for (boolean capsule:new boolean[]{false,true}) {
            GaugeView chip=view(demo(45,true),dark,false,false);
            chip.setCapsule(capsule);
            chip.setSolidBackground(true);
            for (int ms:new int[]{0,600,1200,1800}) {
                surface.eraseColor(0);
                chip.paintFrame(new Canvas(surface),ms);
                if (surface.getPixel(0,0)!=0 || surface.getPixel(w-1,h-1)!=0)
                    throw new AssertionError("rectangular corners outside the voice outline");
                for (int y=0;y<h;y++) for(int x=0;x<w;x++) {
                    double dx=Math.max(0,Math.abs(x+0.5-w/2.0)-(w-h)*0.5);
                    double dy=y+0.5-h/2.0;
                    if (dx*dx+dy*dy<=23*23 && surface.getPixel(x,y)>>>24!=255)
                        throw new AssertionError("original voice can bleed through at "+x+","+y);
                }
            }
            chip.setSolidBackground(false);
            surface.eraseColor(0);
            chip.paintFrame(new Canvas(surface),0);
            if (surface.getPixel(190,4)>>>24==255) throw new AssertionError("side style lost transparency");
        }
        surface.recycle();
    }

    // Synthetic drives through the production classes: a charge, 95 km with a pass, then a 14 km trip.
    private Object[] journey(boolean empty) {
        RangeModel m=new RangeModel();
        Journey j=new Journey();
        Sample s=new Sample();
        s.time=1797505190000L; s.odo=35890; s.soc=s.rawSoc=100; s.gear=10; s.chargeState=2;
        s.instrumentKm=510; s.availableKwh=50.8; s.ratedKwh=54.6;
        m.accept(s); j.record(s,m);
        if (empty) return new Object[]{new Reading(m),j.snapshot(m)};
        double kwh=50.8, odo=35890;
        long time=s.time;
        java.util.Random random=new java.util.Random(7);
        double[] legs={95,14.2};
        for (double leg:legs) {
            double start=odo;
            for (int i=0; odo<start+leg; i++) {
                double km=odo-start;
                boolean stop=i%95>80;
                double grade=leg<20 ? 5*Math.sin(km/2.1)+(km<3?9:0) : 24*Math.sin(km/8)*(km>40&&km<90?1:0.2);
                double speed=stop?0:leg<20?42:72, power=stop?1.9:1.9+speed/100*(12.5+grade+5*random.nextGaussian());
                time+=1000; odo+=speed/3600; kwh-=power/3600;
                s=new Sample();
                s.time=time; s.odo=odo; s.gear=12; s.chargeState=s.chargeLamp=s.cc=0; s.kw=power; s.speed=speed;
                s.rawSoc=100*kwh/50.8; s.soc=Math.ceil(s.rawSoc); s.instrumentKm=5.1*s.soc;
                s.availableKwh=kwh; s.ratedKwh=54.6;
                m.accept(s); j.record(s,m);
            }
            for (int i=0;i<(leg<20?60:1200);i++) {
                time+=1000; kwh-=1.2/3600;
                s=new Sample();
                s.time=time; s.odo=odo; s.gear=10; s.chargeState=s.chargeLamp=s.cc=0; s.kw=1.2;
                s.rawSoc=100*kwh/50.8; s.soc=Math.ceil(s.rawSoc); s.instrumentKm=5.1*s.soc;
                s.availableKwh=kwh; s.ratedKwh=54.6;
                m.accept(s); j.record(s,m);
            }
        }
        m.monthlyKm=524.1; m.monthlyKwh=99.1; m.monthMeasured=true;
        return new Object[]{new Reading(m),j.snapshot(m)};
    }

    // Touch the real chart: a tap selects a point and must not leave the page.
    private static void touch(View root,float share) {
        java.util.ArrayDeque<View> open=new java.util.ArrayDeque<>();
        open.add(root);
        while (!open.isEmpty()) {
            View v=open.remove();
            if (v instanceof EnergyChart) {
                for (int action:new int[]{android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP}) {
                    android.view.MotionEvent e=android.view.MotionEvent.obtain(0,0,action,v.getWidth()*share,200,0);
                    if (!v.dispatchTouchEvent(e)) throw new AssertionError("chart ignores touch");
                    e.recycle();
                }
                return;
            }
            if (v instanceof ViewGroup) for (int i=0;i<((ViewGroup)v).getChildCount();i++) open.add(((ViewGroup)v).getChildAt(i));
        }
        throw new AssertionError("no chart");
    }

    private void pages() throws Exception {
        final int w=1832, h=912;
        Bitmap bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Object[] data=journey(false), blank=journey(true);
        String[] names={"summary","energy-trip","energy-charge","settings","energy-empty","touch-trip","touch-charge"};
        for (int shot=0; shot<names.length*2; shot++) {
            int which=shot/2;
            boolean dark=shot%2==0;
            runOnMainSync(() -> {
                Context base=getTargetContext();
                Configuration mode=new Configuration(base.getResources().getConfiguration());
                mode.uiMode=(mode.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | (dark?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO);
                Context c=new ContextThemeWrapper(base.createConfigurationContext(mode),
                        dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
                SharedPreferences preferences=base.getSharedPreferences("demo",0);
                preferences.edit().putBoolean("capsule",true).putBoolean("rangeChart",which==2||which==6)
                        .putBoolean("sinceCharge",which==2||which==6).apply();
                int[] clicks=new int[3];
                Dashboard page=new Dashboard(c,preferences,new Dashboard.Actions() {
                    public void closePage() {}
                    public void resumeStatistics() {}
                    public void showRecord() { clicks[0]++; }
                    public void showAccess() { clicks[1]++; }
                    public void showEnergyInfo() { clicks[2]++; }
                },which==0?Dashboard.SUMMARY:which==3?Dashboard.SETUP:Dashboard.ENERGY);
                Object[] shown=which==4?blank:data;
                page.update((Reading)shown[0],(Journey.Snapshot)shown[1]);
                page.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                page.layout(0,0,w,h);
                page.jumpDrawablesToCurrentState();
                if (which>=5) touch(page,which==5?0.30f:0.93f);
                verifyText(page);
                android.graphics.drawable.Drawable backdrop=Dashboard.backdrop(new MileageUi(c));
                backdrop.setBounds(-88,-80,w,h+88);
                backdrop.draw(new Canvas(bitmap));
                page.draw(new Canvas(bitmap));
                if (which==0 && dark) verifyChoices(page,preferences,clicks);
            });
            try(FileOutputStream output=getTargetContext().openFileOutput(names[which]+(dark?"-night":"-day")+".png",0)) {
                bitmap.compress(Bitmap.CompressFormat.PNG,100,output);
            }
        }
        bitmap.recycle();
    }

    private void chargingPreview() throws Exception {
        GaugeView[] views = new GaugeView[4];
        runOnMainSync(() -> {
            for (int i=0; i<4; i++) {
                views[i] = view(demo(45,true), i%2==1, false, false);
                views[i].setCapsule(i>=2);
            }
        });
        Bitmap frame = Bitmap.createBitmap(680, 156, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(frame);
        Bitmap initial = null;
        try (ZipOutputStream z = new ZipOutputStream(getTargetContext().openFileOutput("frames.zip", 0))) {
            for (int ms=0; ms<=GaugeView.PULSE_MS; ms+=40) {
                int time=ms;
                runOnMainSync(() -> {
                    for (int i=0; i<4; i++) {
                        c.save();
                        c.translate(i%2*340,i/2*68);
                        c.clipRect(0,0,340,i<2?68:88);
                        c.drawColor(i%2==0 ? 0xffcbd4e3 : 0xff364458);
                        c.translate(20,20);
                        views[i].paintFrame(c,time);
                        c.restore();
                    }
                });
                if (ms==0) initial=frame.copy(Bitmap.Config.ARGB_8888,false);
                if (ms==GaugeView.PULSE_MS/2) {
                    if (initial.getPixel(50,44)!=0xff596474 || frame.getPixel(50,44)!=0xff00ae70
                            || initial.getPixel(390,44)!=0xffffffff || frame.getPixel(390,44)!=0xff37e6a2)
                        throw new Exception("wrong pulse colors");
                    for (int y=0;y<68;y++) for (int x=0;x<680;x++)
                        if (Math.abs(x%340-50)>15 && initial.getPixel(x,y)!=frame.getPixel(x,y))
                            throw new Exception("unexpected movement outside icon");
                }
                if (ms==600 || ms==1800) for (int offset : new int[]{0,340}) {
                    boolean left=initial.getPixel(75+offset,96)!=frame.getPixel(75+offset,96);
                    boolean right=initial.getPixel(297+offset,96)!=frame.getPixel(297+offset,96);
                    if (left!=(ms==600) || right!=(ms==1800))
                        throw new Exception("capsule highlight did not sweep from left to right");
                }
                if (ms==GaugeView.PULSE_MS) {
                    if (!frame.sameAs(initial)) throw new Exception("pulse seam");
                    break;
                }
                z.putNextEntry(new ZipEntry("frame"+ms+".png"));
                frame.compress(Bitmap.CompressFormat.PNG,100,z);
                z.closeEntry();
            }
        }
    }

    @Override public void onStart() {
        if (pagesOnly) {
            Bundle out=new Bundle();
            try {
                pages();
                out.putString("result","rendered");
            } catch (Throwable e) {
                out.putString("result",android.util.Log.getStackTraceString(e));
            }
            finish(0,out);
            return;
        }
        new VoiceCheck(getTargetContext()).run(this);
        Bitmap b = Bitmap.createBitmap(880, 616+GaugeView.CARD_HEIGHT, Bitmap.Config.ARGB_8888);
        runOnMainSync(() -> {
            verifyIcons();
            verifySidebar();
            Canvas c = new Canvas(b);
            for (int i=0; i<2; i++) {
                int x = i*440;
                boolean dark = i == 1;
                verifyCard(dark);
                verifySolidPills(dark);
                c.save();
                c.clipRect(x, 0, x+440, b.getHeight());
                c.drawColor(dark ? 0xff364458 : 0xffcbd4e3);
                c.restore();
                int y = 20;
                for (int level : new int[] {100, 45, 21, 20, 5, 4}) {
                    draw(c, x+70, y, demo(level), dark, false, level == 45);
                    y += 64;
                }
                for (int level : new int[] {65,20,4}) {
                    GaugeView pill=view(demo(level),dark,false,false);
                    pill.setCapsule(true);
                    c.save(); c.translate(x+70,y);
                    pill.draw(c);
                    c.restore();
                    if(dark && level==65) {
                        int color=b.getPixel(x+210,y+6);
                        if(android.graphics.Color.green(color)<150 || android.graphics.Color.green(color)<=android.graphics.Color.red(color))
                            throw new AssertionError("Dark wallpaper capsule green too dim");
                    }
                    y+=64;
                }
                draw(c, x+20, y, demo(45), dark, true, !dark);
            }
        });
        Bundle out = new Bundle();
        out.putBoolean("initialOverlay",android.provider.Settings.canDrawOverlays(getTargetContext()));
        out.putBoolean("initialUsage",StatusContext.access(getTargetContext()));
        out.putString("voiceSlot",new StatusContext(getTargetContext()).voiceState().name());
        out.putString("phoneService",new VoiceCheck(getTargetContext()).phoneSdk(this));
        try (FileOutputStream f = getTargetContext().openFileOutput("states.png", 0)) {
            b.compress(Bitmap.CompressFormat.PNG, 100, f);
            chargingPreview();
            sidebarPreview();
            pages();
            out.putString("result", "rendered");
        } catch (Exception e) {
            out.putString("error", e.toString());
        }
        finish(-1, out);
    }
}
