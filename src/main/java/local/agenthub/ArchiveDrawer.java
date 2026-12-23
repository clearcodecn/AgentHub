package local.agenthub;

import android.view.*;
import android.widget.*;
import org.json.JSONObject;

final class ArchiveDrawer extends HorizontalScrollView {
    final LinearLayout line;
    final int width;
    ArchiveDrawer(MainActivity ui, LinearLayout line, JSONObject row, boolean archived){
        super(ui);
        this.line=line;
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        LinearLayout track=ui.box(false);
        addView(track);
        track.addView(line,1,-2);
        int size=ui.dp(80);
        boolean canArchive=archived||"idle".equals(row.optString("state"))&&("Codex".equals(row.optString("engine"))||"Pi".equals(row.optString("engine")));
        if(canArchive){
            TextView action=ui.button(archived?"取消归档":"归档",ui.ON_ACCENT,ui.ACCENT,()->ui.archive(row,archived));
            action.setBackgroundColor(ui.ACCENT);
            track.addView(action,size,-1);
        }
        if(!archived){
            TextView select=ui.button(ui.pinned(row)?"取消置顶":"置顶",ui.ACCENT,ui.MINT,()->ui.togglePin(row));
            select.setBackgroundColor(ui.MINT);
            track.addView(select,size,-1);
        }
        if(archived||"idle".equals(row.optString("state"))){
            TextView delete=ui.button("删除",ui.ON_ACCENT,ui.RED,()->ui.confirmDelete(row));
            delete.setBackgroundColor(ui.RED);
            track.addView(delete,size,-1);
        }
        for(int i=1;i<track.getChildCount();i++){
            TextView button=(TextView)track.getChildAt(i);
            button.setPadding(0,0,0,0);button.setSingleLine();
            button.setAutoSizeTextTypeUniformWithConfiguration(11,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        width=size*(track.getChildCount()-1);
        line.setOnLongClickListener(v->{
            if(archived)smoothScrollTo(width,0);
            else ui.batch.toggle(row.optString("id"));
            return true;
        });
        line.setOnClickListener(v->{
            if(getScrollX()>0)smoothScrollTo(0,0);
            else if(archived)smoothScrollTo(width,0);
            else ui.enter(row.optString("id"));
        });
    }
    @Override protected void onMeasure(int w,int h){
        line.getLayoutParams().width=MeasureSpec.getSize(w);
        super.onMeasure(w,h);
    }
    @Override public void fling(int velocity){smoothScrollTo(velocity>0?width:0,0);}
    @Override public boolean onTouchEvent(MotionEvent e){
        boolean handled=super.onTouchEvent(e);
        if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL)
            smoothScrollTo(getScrollX()>width/3?width:0,0);
        return handled;
    }
}
