package com.sgmwstarlight.starrange;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Visual primitives for the 160 dpi head unit. */
final class MileageUi {
    static final int BACK=0, GAUGE=1, SETTINGS=2, BOLT=3, FLAG=4, PULSE=5, CALENDAR=6,
            PLUG=7, MONTH=8, BATTERY=9, ODO=10, MORE=11, CLOSE=12, HISTORY=13, EYE=14, STYLE=15,
            DISPLAY=16, POSITION=17,
            NAVIGATE=18, CHARGED=19, STAR=20, DOWN=21, INFO=22, WHEEL=23, THERMO=24, RECOVER=25, PARKED=26, ROUTE=27;
    static final int GITHUB=28;
    static final Typeface NUMBER=Typeface.create("sans-serif",Typeface.NORMAL);
    static final int MATCH=-1, WRAP=-2;
    final boolean night;
    final int bg, sheet, rail, ink, muted, stroke, brand, active, soft, icon, selection;
    // Trip and energy pages: selected fill, segment track, chart grid and accents.
    final int pick, track, popup, grid, blue, good, warm, above, below;
    final Context c;

    MileageUi(Context c) {
        this.c = c;
        night=(c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        bg=night?0xff111219:0xffdfdfe8;
        sheet=night?0xff262833:0xfff2f2f7;
        rail=night?0xff1b1c27:0xffe6e6ee;
        ink=night?0xfff4f5f8:0xff17181d;
        muted=night?0xffa3a5b2:0xff666874;
        icon=night?0xffd0d2dc:0xff33353e;
        stroke=night?0xff383a47:0xffdcdce5;
        brand=night?0xff5be2bf:0xff007d67;
        soft=night?0xff173d3b:0xffe7f8f2;
        active=night?0xff2f4a59:0xff20394e;
        selection=night?0xff47cbad:0xff09a78a;
        pick=night?0xff50525f:0xfffcfcff;
        track=night?0xff30323e:0xffd2d2dd;
        popup=night?0xff343643:0xffffffff;
        grid=night?0xff474a59:0xffbcbdc9;
        blue=night?0xff4b8cff:0xff1463f3;
        good=night?0xff2fd578:0xff149447;
        warm=0xffff5a1f;
        above=night?0xfff7bd27:0xffe0631b;
        below=night?0xff2fdc82:0xff1a9a4c;
    }

    static GradientDrawable round(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(radius);
        d.setColor(color);
        return d;
    }

    static Drawable touch(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x2845889f),round(color,radius),round(0xffffffff,radius));
    }

    static LinearLayout.LayoutParams lp(int w,int h) { return new LinearLayout.LayoutParams(w,h); }
    static LinearLayout.LayoutParams weighted(int w,int h,float f) { return new LinearLayout.LayoutParams(w,h,f); }
    LinearLayout line(boolean vertical) {
        LinearLayout l=new LinearLayout(c);
        l.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        l.setGravity(vertical?Gravity.START:Gravity.CENTER_VERTICAL);
        return l;
    }
    TextView text(String value, int size, int color, boolean bold) {
        TextView v=new TextView(c);
        v.setIncludeFontPadding(false);
        v.setSingleLine(true);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX,size);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setText(value);
        return v;
    }
    void gap(LinearLayout parent, int w,int h) { parent.addView(new View(c),lp(w,h)); }
    View rule(LinearLayout parent, int inset) {
        View divider=new View(c);
        divider.setBackgroundColor(stroke);
        LinearLayout.LayoutParams p=lp(MATCH,1);
        p.leftMargin=inset;
        parent.addView(divider,p);
        return divider;
    }
    Mark mark(int which,int color) {return new Mark(c,which,color);}

    final class Metric extends LinearLayout {
        private final TextView number;
        private final String unit;
        private final int unitSize;
        private String last;
        Metric(String name, String unit, int glyph, boolean focus, boolean compact) {
            super(MileageUi.this.c);
            this.unit=unit;
            unitSize=compact?20:25;
            setGravity(Gravity.CENTER_VERTICAL);
            if(glyph>=0) {
                addView(mark(glyph,focus?brand:icon),lp(36,36));
                gap(this,24,1);
            }
            addView(text(name,compact?23:28,ink,false),weighted(0,MATCH,1));
            number=text("",compact?30:41,focus?brand:ink,false);
            number.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
            number.setFontFeatureSettings("tnum");
            addView(number,lp(WRAP,MATCH));
            bind("—");
        }

        void bind(String value) {
            if(value.equals(last)) return;
            last=value;
            SpannableString label=new SpannableString(value+"  "+unit);
            int flags=Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
            label.setSpan(new StyleSpan(Typeface.BOLD),0,value.length(),flags);
            label.setSpan(new AbsoluteSizeSpan(unitSize),value.length(),label.length(),flags);
            label.setSpan(new ForegroundColorSpan(muted),value.length(),label.length(),flags);
            number.setText(label);
        }
    }

    static final class Mark extends View {
        private final int id;
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path=new Path();
        Mark(Context c,int id,int color) {
            super(c);
            this.id=id;
            p.setColor(color);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        void tint(int color) { if(p.getColor()!=color) {p.setColor(color);invalidate();} }
        private void segment(Canvas c,float a,float b,float d,float e) {c.drawLine(a,b,d,e,p);}
        private void chain(Canvas c,float... xy) {
            path.rewind();
            path.moveTo(xy[0],xy[1]);
            for (int i=2;i<xy.length;i+=2) path.lineTo(xy[i],xy[i+1]);
            c.drawPath(path,p);
        }
        private Path github() {
            float[] curves={-.4f,.08f,-.55f,-.17f,-.55f,-.38f, 0,-.27f,.01f,-1.13f,.01f,-2.2f,
                    0,-.75f,-.25f,-1.23f,-.54f,-1.48f, 1.78f,-.2f,3.65f,-.88f,3.65f,-3.95f,
                    0,-.88f,-.31f,-1.59f,-.82f,-2.15f, .08f,-.2f,.36f,-1.02f,-.08f,-2.12f,
                    0,0,-.67f,-.22f,-2.2f,.82f, -.64f,-.18f,-1.32f,-.27f,-2,-.27f,
                    -.68f,0,-1.36f,.09f,-2,.27f, -1.53f,-1.03f,-2.2f,-.82f,-2.2f,-.82f,
                    -.44f,1.1f,-.16f,1.92f,-.08f,2.12f, -.51f,.56f,-.82f,1.28f,-.82f,2.15f,
                    0,3.06f,1.86f,3.75f,3.64f,3.95f, -.23f,.2f,-.44f,.55f,-.51f,1.07f,
                    -.46f,.21f,-1.61f,.55f,-2.33f,-.66f, -.15f,-.24f,-.6f,-.83f,-1.23f,-.82f,
                    -.67f,.01f,-.27f,.38f,.01f,.53f, .34f,.19f,.73f,.9f,.82f,1.13f,
                    .16f,.45f,.68f,1.31f,2.69f,.94f, 0,.67f,.01f,1.3f,.01f,1.49f,
                    0,.21f,-.15f,.45f,-.55f,.38f};
            path.rewind();
            path.arcTo(0,0,16,16,-90,161.4f,true);
            for(int i=0;i<curves.length;i+=6)
                path.rCubicTo(curves[i],curves[i+1],curves[i+2],curves[i+3],curves[i+4],curves[i+5]);
            path.arcTo(0,0,16,16,108.6f,161.4f,false);
            path.close();
            return path;
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float scale=Math.min(getWidth()-getPaddingLeft()-getPaddingRight(),
                    getHeight()-getPaddingTop()-getPaddingBottom())/32f;
            canvas.save();
            canvas.translate((getWidth()-scale*32)/2,(getHeight()-scale*32)/2);
            canvas.scale(scale,scale);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.15f);
            switch(id) {
                case BACK:
                    chain(canvas,19,7,10,16,19,25); break;
                case MORE:
                    chain(canvas,12,7,21,16,12,25); break;
                case CLOSE:
                    segment(canvas,8,8,24,24); segment(canvas,24,8,8,24); break;
                case GAUGE:
                    canvas.drawArc(3,5,29,31,144,252,false,p);
                    segment(canvas,16,19,22,12);
                    canvas.drawCircle(16,19,1.6f,p);
                    segment(canvas,6,25,26,25); break;
                case SETTINGS:
                    // Eight identical teeth, centered on both axes. The valleys
                    // and flat tips are mirrored around each radial centerline.
                    path.rewind();
                    for(int i=0;i<32;i++) {
                        int k=i%4;
                        double offset=k==0?-13:k==1?-7:k==2?7:13;
                        double angle=Math.toRadians(45*(i/4)+offset);
                        float r=k==1||k==2?13.5f:10.6f;
                        float x=16+(float)Math.cos(angle)*r,y=16+(float)Math.sin(angle)*r;
                        if(i==0) path.moveTo(x,y); else path.lineTo(x,y);
                    }
                    path.close(); canvas.drawPath(path,p); canvas.drawCircle(16,16,4.3f,p); break;
                case BOLT:
                    chain(canvas,18,3,6,18,15,18,13,29,26,13,17,13,18,3); break;
                case FLAG:
                    segment(canvas,6,5,6,28);
                    path.rewind();path.moveTo(6,6);path.cubicTo(14,0,19,12,26,6);
                    path.lineTo(26,19);path.cubicTo(18,25,14,13,6,19);canvas.drawPath(path,p);break;
                case PULSE:
                    chain(canvas,3,17,9,17,14,6,19,26,23,14,25,17,29,17);break;
                case MONTH: case CALENDAR:
                    canvas.drawRoundRect(4.5f,6.5f,27.5f,27.5f,4,4,p);
                    segment(canvas,10,4,10,9);segment(canvas,22,4,22,9);segment(canvas,5,13,27,13);
                    p.setStyle(Paint.Style.FILL);
                    if(id==MONTH) {
                        for(int x=10;x<=22;x+=6) for(int y=18;y<=23;y+=5)canvas.drawCircle(x,y,1.3f,p);
                    } else canvas.drawCircle(16,20,2.3f,p);
                    break;
                case PLUG:
                    segment(canvas,11,3,11,10);segment(canvas,21,3,21,10);segment(canvas,5,10,27,10);
                    path.rewind();path.moveTo(7.5f,10);path.lineTo(7.5f,14);
                    path.cubicTo(7.5f,26,24.5f,26,24.5f,14);path.lineTo(24.5f,10);
                    canvas.drawPath(path,p);segment(canvas,16,23,16,29); break;
                case BATTERY:
                    canvas.drawRoundRect(3,8,26,24,3,3,p);segment(canvas,29,14,29,18);
                    segment(canvas,8,13,8,19);segment(canvas,13,13,13,19);segment(canvas,18,13,18,19);break;
                case ODO:
                    canvas.drawRoundRect(3,7,29,25,5,5,p);
                    segment(canvas,10,13,10,19);segment(canvas,16,13,16,19);segment(canvas,22,13,22,19);break;
                case HISTORY:
                    canvas.drawRoundRect(4,3,28,29,5,5,p);
                    segment(canvas,10,11,22,11);segment(canvas,10,16,22,16);
                    segment(canvas,10,21,22,21);break;
                case EYE:
                    path.rewind(); path.moveTo(2,16);path.cubicTo(10,2,22,2,30,16);
                    path.cubicTo(22,30,10,30,2,16);canvas.drawPath(path,p);
                    canvas.drawCircle(16,16,4.6f,p);break;
                case STYLE:
                    canvas.drawRoundRect(2,8,30,24,8,8,p);
                    segment(canvas,11,16,21,16);break;
                case POSITION:
                    for(int corner=0;corner<4;corner++) {
                        chain(canvas,4,11,4,4,11,4);
                        canvas.rotate(90,16,16);
                    }
                    canvas.drawCircle(16,16,4.6f,p);break;
                case DISPLAY:
                    canvas.drawCircle(16,16,12.7f,p);
                    chain(canvas,22.2f,9.8f,18.3f,18.3f,9.8f,22.2f,13.7f,13.7f,22.2f,9.8f);
                    break;
                case DOWN:
                    chain(canvas,7,12,16,21,25,12); break;
                case INFO:
                    canvas.drawCircle(16,16,12.7f,p);
                    segment(canvas,16,15,16,22);
                    canvas.drawCircle(16,10.4f,0.6f,p); break;
                case ROUTE:
                    path.rewind();path.moveTo(5,7);path.lineTo(21,7);
                    path.cubicTo(28,7,28,16,21,16);path.lineTo(11,16);
                    path.cubicTo(4,16,4,25,11,25);path.lineTo(21,25);
                    canvas.drawPath(path,p);canvas.drawCircle(26.5f,25,2.2f,p);break;
                case WHEEL:
                    canvas.drawCircle(16,16,12.7f,p);canvas.drawCircle(16,16,3.6f,p);
                    segment(canvas,4,15,12,15);segment(canvas,20,15,28,15);segment(canvas,16,20,16,28);break;
                case THERMO:
                    path.rewind();path.moveTo(12,18);path.lineTo(12,7);path.cubicTo(12,2,20,2,20,7);
                    path.lineTo(20,18);path.cubicTo(27,24,20,30,16,30);path.cubicTo(12,30,5,24,12,18);
                    canvas.drawPath(path,p);segment(canvas,16,11,16,22);
                    canvas.drawCircle(16,23.5f,1.4f,p);break;
                case RECOVER:
                    canvas.drawArc(4,4,28,28,-60,285,false,p);
                    chain(canvas,17,4,23,5.5f,20.5f,11);
                    chain(canvas,17,10,12.5f,17,19,17,15,23);break;
                case PARKED:
                    chain(canvas,10,28,10,4);
                    path.rewind();path.moveTo(10,4.5f);path.lineTo(16,4.5f);
                    path.cubicTo(26,4.5f,26,18,16,18);path.lineTo(10,18);canvas.drawPath(path,p);break;
                case NAVIGATE:
                    p.setStyle(Paint.Style.FILL_AND_STROKE);
                    chain(canvas,28,4,18,28,14.5f,17.5f,4,14,28,4);break;
                case STAR: case CHARGED: {
                    int tone=p.getColor();
                    p.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(16,16,14,p);
                    p.setColor(0xffffffff);
                    path.rewind();
                    if(id==STAR) for(int i=0;i<10;i++) {
                        double angle=Math.toRadians(36*i-90);
                        float r=i%2==0?8.2f:3.6f,x=16+(float)Math.cos(angle)*r,y=16+(float)Math.sin(angle)*r;
                        if(i==0) path.moveTo(x,y); else path.lineTo(x,y);
                    } else {
                        path.moveTo(18,6);path.lineTo(10,17.5f);path.lineTo(15.4f,17.5f);
                        path.lineTo(14,26);path.lineTo(22,14.3f);path.lineTo(16.6f,14.3f);
                    }
                    path.close();canvas.drawPath(path,p);
                    p.setColor(tone);break;
                }
                case GITHUB:
                    // GitHub mark on its original 16 unit grid.
                    canvas.scale(2,2);
                    p.setStyle(Paint.Style.FILL);
                    canvas.drawPath(github(),p);break;
                default: break;
            }
            canvas.restore();
        }
    }
}
