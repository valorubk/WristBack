package dev.round.wristback;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

/** Countdown and result share the same space so the target stays visible. */
final class TrialDial extends View {
    static final int SECONDS=12;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int accent;
    private int value=SECONDS+1;
    public TrialDial(Context c){this(c,Face.MINT);}
    TrialDial(Context c,int accent){super(c);this.accent=accent;}
    void set(int seconds){value=seconds;invalidate();}
    @Override protected void onDraw(Canvas c){
        c.scale(getWidth()/64f,getHeight()/64f);
        int color=value<0?Face.AMBER:accent;
        p.setStyle(Paint.Style.FILL);p.setColor(0xff172126);c.drawCircle(32,32,31,p);
        p.setStrokeCap(Paint.Cap.ROUND);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(3.5f);
        p.setColor(0xff334047);c.drawCircle(32,32,29,p);
        p.setColor(color);
        if(value>0){
            c.drawArc(3,3,61,61,-90,Math.min(360,value*360f/SECONDS),false,p);
            p.setTextSize(24);p.setTypeface(Typeface.DEFAULT_BOLD);p.setStyle(Paint.Style.FILL);
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText(value>SECONDS?"···":Integer.toString(value),32,40,p);
        }else if(value==0){
            c.drawCircle(32,32,29,p);
            p.setStrokeWidth(4.5f);c.drawLine(19,32,28,41,p);c.drawLine(28,41,46,23,p);
        }else{
            c.drawCircle(32,32,29,p);p.setStrokeWidth(4);
            c.drawLine(32,20,32,34,p);c.drawPoint(32,43,p);
        }
    }
}
