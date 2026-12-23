package com.sgmwstarlight.starrange;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

/** F511C left shortcut column. Only the number has a touch target. */
final class SideGauge extends View {
    static final int WIDTH=88, HEIGHT=990, STEP=116;
    static final int SIZE=64, LEFT=(WIDTH-SIZE)/2, TOP=236-STEP-SIZE/2;
    static final int CARD_LEFT=WIDTH+20, CARD_TOP=TOP;
    static final float TRACK_ALPHA=0.58f;
    private static final float DIAMETER=40, STROKE=2.2f;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Rect bounds = new Rect();
    private final Fill preview;
    private String number = "—";
    private int ink;

    SideGauge(Context context,boolean preview) {
        super(context);
        this.preview=preview ? new Fill() : null;
        setSoundEffectsEnabled(false);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        if (preview) setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void update(Reading reading,boolean white,boolean cltc) {
        number=reading.distance(cltc);
        ink=white ? 0xffffffff : 0xff0b1016;
        if (preview!=null) preview.update(reading.soc,white,reading.charging);
        else setContentDescription(Reading.title(cltc)+" "+number+" 公里，电量 "+reading.percent+"%");
        invalidate();
    }

    // A dark wallpaper absorbs much of the fill. Lift the source color
    // there while keeping the white system icons legible.
    private static int tint(int soc,boolean dark) {
        if (soc<5) return dark ? 0xd4ff9b9e : 0xc4ff7981;
        if (soc<=20) return dark ? 0xd4ffe57c : 0xc4ffcf52;
        return dark ? 0xd47affba : 0xc44beca1;
    }

    @Override protected void onDraw(Canvas c) {
        float x=getWidth()/2f, y=getHeight()/2f;
        if (preview!=null) {
            float half=WIDTH/4f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x1777808e);
            c.drawRect(x-half,0,x+half,getHeight(),paint);
            c.saveLayerAlpha(x-half,0,x+half,getHeight(),Math.round(255*TRACK_ALPHA));
            c.translate(x-half,0);
            preview.draw(c,2*half,getHeight(),preview.target,preview.elapsed());
            c.restore();
            if (preview.animating() && isAttachedToWindow() && isShown()) postInvalidateOnAnimation();
            c.save();
            c.scale(0.9f,0.9f,x,y);
        }
        if (isPressed()) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x247d94a6);
            c.drawCircle(x,y,24,paint);
        }
        paint.setColor(ink);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(STROKE);
        c.drawCircle(x,y,(DIAMETER-STROKE)/2,paint);
        paint.setStyle(Paint.Style.FILL);
        centered(c,number,x,y-4.75f,number.length()>=3 ? 15f : 16.5f);
        centered(c,"km",x,y+7.25f,10.5f);
        if (preview!=null) c.restore();
    }

    private void centered(Canvas canvas,String text,float x,float y,float size) {
        paint.setTextSize(size);
        paint.getTextBounds(text,0,text.length(),bounds);
        if (bounds.width()>26) {
            paint.setTextSize(size*26/bounds.width());
            paint.getTextBounds(text,0,text.length(),bounds);
        }
        canvas.drawText(text,x-bounds.exactCenterX(),y-bounds.exactCenterY(),paint);
    }

    /** Transparent, non-interactive underlay below SystemUI's NavigationBar. */
    static final class Track extends View {
        private final Fill fill=new Fill();
        private final ValueAnimator levelChange=new ValueAnimator();
        private float level=-1;

        Track(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            levelChange.setDuration(650);
            levelChange.addUpdateListener(a -> {
                level=(float)a.getAnimatedValue();
                invalidate();
            });
        }

        void update(int value,boolean darkBackground,boolean plugged) {
            int before=fill.target;
            if (!fill.update(value,darkBackground,plugged)) return;
            invalidate();
            if (before==value) return;
            levelChange.cancel();
            if (!isAttachedToWindow() || !isShown() || level<0 || value<0) {
                level=value;
            } else {
                levelChange.setFloatValues(level,value);
                levelChange.start();
            }
        }

        @Override protected void onDetachedFromWindow() {
            levelChange.cancel();
            level=fill.target;
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas c) {
            paintFrame(c,fill.elapsed());
            if (fill.animating() && isAttachedToWindow() && isShown()) postInvalidateOnAnimation();
        }

        void paintFrame(Canvas c,long elapsed) {
            fill.draw(c,getWidth(),getHeight(),level,elapsed);
        }
    }

    /** Same color, edge profile and charging motion in settings and on the car. */
    private static final class Fill {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix transform=new Matrix();
        private LinearGradient edge, sweep;
        private int color, target=-1;
        private boolean dark, charging;
        private long pulseStart;

        boolean update(int value,boolean darkBackground,boolean plugged) {
            if (value==target && dark==darkBackground && charging==plugged) return false;
            target=value;
            dark=darkBackground;
            int next=tint(value,dark);
            if (next!=color) {
                color=next;
                edge=sweep=null;
            }
            if (plugged && !charging) pulseStart=SystemClock.uptimeMillis();
            charging=plugged;
            return true;
        }

        boolean animating() { return charging && target>=0; }
        long elapsed() { return charging ? SystemClock.uptimeMillis()-pulseStart : 0; }

        // Place the midpoint of the fade at the SOC. The two halves add up
        // to the same filled area as an abrupt edge, even at 1% and 99%.
        private void drawLevel(Canvas c,float width,float height,float level) {
            if (level<=0) return;
            float top=height*(100-level)/100f;
            float radius=Math.min(Math.min(20f,height*0.09f),0.75f*Math.min(top,height-top));
            if (radius<0.5f) {
                paint.setColor(color);
                c.drawRect(0,top,width,height,paint);
                return;
            }
            if (edge==null) {
                int rgb=color&0x00ffffff, alpha=color>>>24;
                edge=new LinearGradient(0,-1,0,1,
                        new int[]{rgb,rgb|(alpha/8<<24),rgb|((alpha-alpha/8)<<24),color},
                        new float[]{0,.25f,.75f,1},Shader.TileMode.CLAMP);
            }
            transform.setScale(1,radius);
            transform.postTranslate(0,top);
            edge.setLocalMatrix(transform);
            paint.setColor(0xffffffff);
            paint.setShader(edge);
            c.drawRect(0,top-radius,width,height,paint);
            paint.setShader(null);
        }

        void draw(Canvas c,float width,float height,float level,long elapsed) {
            if (target<0) return;
            drawLevel(c,width,height,level);
            if (!charging) return;
            // A light crest and a longer, colored tail move independently
            // of the level. Both ends are transparent at the loop seam.
            if (sweep==null) {
                int tail=target<5 ? 0xff5965 : target<=20 ? 0xffbd32 : 0x00d78e;
                sweep=new LinearGradient(0,0,0,1,
                        new int[]{0x00ffffff,0x18ffffff,dark?0x9affffff:0xb8ffffff,
                                0x52ffffff,0x79000000|tail,0x2a000000|tail,tail},
                        new float[]{0,.12f,.30f,.42f,.60f,.79f,1},Shader.TileMode.CLAMP);
            }
            float phase=(elapsed%GaugeView.PULSE_MS)/(float)GaugeView.PULSE_MS;
            float band=height*0.48f, y=height-(height+band)*phase;
            transform.setScale(1,band);
            transform.postTranslate(0,y);
            sweep.setLocalMatrix(transform);
            paint.setColor(0xffffffff);
            paint.setShader(sweep);
            c.drawRect(0,y,width,y+band,paint);
            paint.setShader(null);
        }
    }
}
