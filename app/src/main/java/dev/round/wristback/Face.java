package dev.round.wristback;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

final class Face {
    static final int MINT = 0xff7af4c4, BLUE = 0xff99c4ff, WHITE = 0xfff6f8fa,
            DIM = 0xffa4afb7, ROW = 0xff191e22, AMBER = 0xffffce82;
    static final int BACK=1, HOME=2, EXCLUDE=3, TEST=4, TUNE=5, HAPTIC=6, POWER=7, SERVICE=8,
            CHECK=9, ARROW=10, SWITCH=11, LEFT=12, HISTORY=13, TURN_ICON=14, SHAKE_ICON=15, DOUBLE_ICON=16, MODE_ICON=17, LIGHT_ICON=18, CARDS=19;
    final Context context;
    final ScrollView scroll;
    final LinearLayout list;
    final int width;
    private final float unit;

    Face(Context c) {
        context=c;
        var metrics=c.getResources().getDisplayMetrics();
        unit=Math.min(metrics.widthPixels,metrics.heightPixels)/240f;
        width=d(202);
        scroll=new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setFocusable(true);
        list=box(true);
        list.setPadding(0,d(10),0,d(61));
        scroll.addView(list,new ScrollView.LayoutParams(-1,-2));
        scroll.setOnScrollChangeListener((v,x,y,x0,y0)->curve());
        scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->curve());
        list.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->curve());
    }
    int d(float n){return Math.round(n*unit);}
    void curve() {
        for(int i=0;i<list.getChildCount();i++){
            View item=list.getChildAt(i);
            float center = (item.getTop()+item.getHeight()/2f-scroll.getScrollY())/unit;
            float edge=Math.min(center,240-center);
            float factor=1f-Math.max(0, Math.min(0.33f,(62-edge)/150f));
            item.setScaleX(factor); item.setScaleY(factor);
            item.setAlpha(Math.max(0.13f,Math.min(1,(edge+6)/40)));
        }
    }
    LinearLayout box(boolean vertical) {
        LinearLayout b=new LinearLayout(context);
        b.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        return b;
    }
    TextView text(String s,float sp,int color,boolean bold) {
        TextView t=new TextView(context);
        t.setText(s);t.setTextSize(TypedValue.COMPLEX_UNIT_PX,d(sp));
        t.setTextColor(color);t.setIncludeFontPadding(false);t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }
    void background(View v,int color,int radius){
        GradientDrawable g=new GradientDrawable();
        g.setCornerRadius(d(radius));g.setColor(color);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x29ffffff),g,null));
    }
    void put(View v,int w,int h,int space) {
        var lp=new LinearLayout.LayoutParams(d(w),h<0 ? h : d(h));
        lp.topMargin=d(space);list.addView(v,lp);
    }
    TextView note(String s){
        TextView txt=text(s,12,DIM,false);
        txt.setSingleLine(false);txt.setLineSpacing(d(2),1f);
        txt.setPadding(0,d(4),0,d(4));
        put(txt,177,-2,4);return txt;
    }
    TextView button(String label, boolean filled, Runnable onTap) {
        TextView v=text(label,15,filled?0xff09382b:WHITE,true);
        background(v,filled?MINT:ROW,25);
        put(v,178,48,7);v.setOnClickListener(x->onTap.run());return v;
    }
    TextView header(String title,Runnable back){
        LinearLayout h=box(false);
        if(back!=null) {
            h.addView(new Mark(LEFT,MINT),d(19),d(19));
            h.setPadding(0,0,d(10),0);h.setOnClickListener(v->back.run());
        }
        TextView name=text(title,18,WHITE,true);
        h.addView(name,-2,-2);put(h,164,42,0);
        return name;
    }
    void title(boolean connected,boolean paused,Runnable onTap) {
        LinearLayout h=box(false);
        h.addView(text("腕返",19,WHITE,true),-2,-2);
        TextView state=text(!connected?"  ● 未连接":paused?"  ● 已暂停":"  ● 已开启",
                11.5f,!connected||paused?AMBER:MINT,true);
        h.addView(state,-2,-2);put(h,165,42,0);
        h.setOnClickListener(v->onTap.run());
    }
    final class Row extends LinearLayout {
        final TextView title, subtitle;
        final Mark trailing;
        final int accent;
        final ImageView icon;
        Row(int mark, int tint, String label, String detail, int end, Runnable click){
            super(context);
            accent=tint;
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(d(14),0,d(14),0);
            icon=new ImageView(context);
            if(mark==0) addView(icon,d(26),d(26));
            else addView(new Mark(mark,tint),d(25),d(25));
            LinearLayout textBox=box(true);textBox.setGravity(Gravity.CENTER_VERTICAL);
            textBox.setPadding(d(10),0,d(4),0);
            title=text(label,15,WHITE,true);title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            textBox.addView(title,-1,-2);
            subtitle=text(detail,11.5f,DIM,false);
            subtitle.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            textBox.addView(subtitle,-1,-2);
            if(detail==null) subtitle.setVisibility(GONE);
            addView(textBox,new LinearLayout.LayoutParams(0,-1,1));
            trailing=new Mark(end, end==ARROW?DIM:tint);
            addView(trailing,d(end==SWITCH?34:21),d(22));
            background(this,ROW,23);
            setOnClickListener(v->click.run());
            put(this,202,51,4);
            setContentDescription(detail==null?label:label+"，"+detail);
        }
        void select(boolean selected) {
            setSelected(selected);trailing.checked=selected;trailing.invalidate();
            if(trailing.kind==CHECK) background(this,selected?0xff123a33:ROW,23);
            if(android.os.Build.VERSION.SDK_INT>=30) setStateDescription(trailing.kind==CHECK?
                    (selected?"已排除":"未排除"):(selected?"已开启":"已关闭"));
        }
    }
    final class Mark extends View {
        final int kind;
        final int tint;
        boolean checked;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path=new Path();
        Mark(int kind,int tint){
            super(context);this.kind=kind;this.tint=tint;
            paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
        }
        void drawPath(Canvas c,float... p) {
            path.reset();path.moveTo(p[0],p[1]);
            for(int i=2;i<p.length;i+=2)path.lineTo(p[i],p[i+1]);
            c.drawPath(path,paint);
        }
        @Override protected void onDraw(Canvas c) {
            paint.setColor(tint);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2.05f);
            if(kind==SWITCH){
                c.scale(getWidth()/34f,getHeight()/22f);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(checked?tint:0xff485058);
                c.drawRoundRect(0,1,34,21,11,11,paint);
                paint.setColor(checked?0xff092824:0xffb7c0c7);
                c.drawCircle(checked?24:10,11,7,paint);return;
            }
            c.scale(getWidth()/24f,getHeight()/24f);
            switch(kind) {
                case TURN_ICON:
                    c.drawArc(3,3,21,21,-150,115,false,paint);
                    drawPath(c,15,7,20,7,20,2);
                    c.drawArc(3,3,21,21,30,115,false,paint);
                    drawPath(c,9,17,4,17,4,22);break;
                case LIGHT_ICON:
                    c.drawCircle(12,12,4.6f,paint);
                    for(int i=0;i<8;i++){
                        c.drawLine(12,1.5f,12,4.2f,paint);
                        c.rotate(45,12,12);
                    }
                    break;
                case MODE_ICON:
                    drawPath(c,3,7,21,7,17,3);drawPath(c,21,17,3,17,7,21);break;
                case DOUBLE_ICON:
                    for (int i=6;i<=18;i+=12){
                        drawPath(c,i-4,9,i-4,15);drawPath(c,i,5,i,19);drawPath(c,i+4,9,i+4,15);
                    }
                    break;
                case SHAKE_ICON:
                    drawPath(c,2,10,2,14);drawPath(c,7,6,7,18);
                    drawPath(c,12,3,12,21);drawPath(c,17,6,17,18);
                    drawPath(c,22,10,22,14);break;
                case BACK:
                    drawPath(c,9,4,3,10,9,16);
                    path.reset();path.moveTo(4,10);path.lineTo(15,10);
                    path.cubicTo(23,10,23,20,15,20);path.lineTo(12,20);c.drawPath(path,paint); break;
                case HOME:
                    drawPath(c,3,10,12,3,21,10,21,19,19,21,5,21,3,19,3,10);
                    drawPath(c,9,16,15,16);break;
                case EXCLUDE:
                    c.drawRoundRect(3,3,10,10,2,2,paint);c.drawRoundRect(14,3,21,10,2,2,paint);
                    c.drawRoundRect(3,14,10,21,2,2,paint);drawPath(c,14,17.5f,21,17.5f);break;
                case TUNE:
                    drawPath(c,3,7,7,7);drawPath(c,13,7,21,7);c.drawCircle(10,7,3,paint);
                    drawPath(c,3,17,12,17);drawPath(c,18,17,21,17);c.drawCircle(15,17,3,paint);break;
                case CARDS:
                    c.drawRoundRect(3,6,17,21,3,3,paint);
                    drawPath(c,7,3,18,3,21,6,21,16);
                    drawPath(c,7,11,13,11);drawPath(c,7,15,11,15);break;
                case HISTORY:
                    c.drawArc(3,3,21,21,-121,314,false,paint);
                    drawPath(c,2,4,2,10,8,10);drawPath(c,12,7,12,12,16,14);break;
                case TEST: drawPath(c,2,12,6,12,9,4,14,20,17,12,22,12);break;
                case HAPTIC:
                    c.drawRoundRect(7,4,17,20,3,3,paint);
                    drawPath(c,3,8,3,16);drawPath(c,21,8,21,16);break;
                case POWER: c.drawArc(3,3,21,21,-52,284,false,paint);drawPath(c,12,2,12,11);break;
                case SERVICE: drawPath(c,12,2,21,6,20,15,17,19,12,22,7,19,4,15,3,6,12,2);
                    drawPath(c,8,12,11,15,16,9);break;
                case CHECK:
                    paint.setStyle(checked?Paint.Style.FILL:Paint.Style.STROKE);
                    paint.setColor(checked?MINT:0xff59616a);c.drawCircle(12,12,10,paint);
                    if(checked){paint.setStyle(Paint.Style.STROKE);paint.setColor(0xff042f28);
                        drawPath(c,7,12,10,15,17,8);}break;
                case ARROW:drawPath(c,10,6,16,12,10,18);break;
                case LEFT:drawPath(c,15,6,9,12,15,18);break;
            }
        }
    }
}
