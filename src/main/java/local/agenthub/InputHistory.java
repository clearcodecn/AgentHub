package local.agenthub;

import android.app.AlertDialog;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

final class InputHistory {
    final MainActivity ui;
    final String source;
    final LinearLayout body;
    final Set<String> seen=new HashSet<>();
    final ArrayList<Runnable> jumps=new ArrayList<>();
    final ArrayAdapter<String> entries;
    final AlertDialog dialog;
    final Button more;
    String cursor="";

    InputHistory(MainActivity ui){
        this.ui=ui;source=ui.id;body=ui.body;
        entries=new ArrayAdapter<String>(ui,android.R.layout.simple_list_item_1){
            @Override public View getView(int pos,View old,ViewGroup parent){
                TextView v=(TextView)super.getView(pos,old,parent);
                v.setTextSize(15);v.setTextColor(ui.INK);v.setMaxLines(3);
                v.setEllipsize(android.text.TextUtils.TruncateAt.END);
                v.setPadding(ui.dp(20),ui.dp(10),ui.dp(20),ui.dp(10));
                return v;
            }
        };
        for(int i=body.getChildCount()-1;i>=0;i--){
            View v=body.getChildAt(i);
            if(v.getTag() instanceof JSONObject){
                JSONObject m=(JSONObject)v.getTag();
                if(!m.optString("id").isEmpty())seen.add(m.optString("id"));
                if("我".equals(m.optString("who")))add(m,()->jump(v,m));
            }else if(v.getTag() instanceof String){
                entries.add((String)v.getTag());jumps.add(()->jump(v,null));
            }
        }
        dialog=new AlertDialog.Builder(ui).setTitle("我的输入")
            .setAdapter(entries,(d,i)->jumps.get(i).run())
            .setNegativeButton("关闭",null).setNeutralButton("更早记录",null).create();
        dialog.show();
        more=dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        if(source.equals("hub"))finish();
        else{
            more.setOnClickListener(v->load());
            if(entries.isEmpty())load();
        }
    }
    void add(JSONObject m,Runnable jump){
        String text=m.optString("text").stripLeading();
        entries.add((m.optBoolean("photo")?"[图片] ":"")+text.substring(0,Math.min(180,text.length())));
        jumps.add(jump);
    }
    void finish(){
        more.setVisibility(View.GONE);
        if(entries.isEmpty())dialog.setTitle("暂无输入记录");
    }
    void load(){
        more.setEnabled(false);more.setText("加载中…");
        ui.net.execute(()->{
            try{
                JSONObject data=Api.call(ui,"op","history","id",source,"key",cursor);
                JSONArray page=data.getJSONArray("chat");
                ui.runOnUiThread(()->{
                    if(!dialog.isShowing()||ui.isDestroyed()||body!=ui.body)return;
                    int before=entries.getCount();
                    append(page);
                    cursor=data.optString("cursor");
                    if(cursor.isEmpty())finish();
                    else if(before==entries.getCount()){load();return;}
                    else{more.setEnabled(true);more.setText("更早记录");}
                    if(before<entries.getCount())dialog.getListView().setSelection(before);
                });
            }catch(Exception e){ui.runOnUiThread(()->{
                if(!dialog.isShowing())return;
                more.setEnabled(true);more.setText("重试");ui.toast(e.getMessage());
            });}
        });
    }
    void append(JSONArray page){
        for(int i=page.length()-1;i>=0;i--){
            JSONObject m=page.optJSONObject(i);
            if(!"我".equals(m.optString("who"))||!seen.add(m.optString("id")))continue;
            int index=i;
            add(m,()->{
                if(body!=ui.body)return;
                ui.clearEarlier();
                View current=find(m);
                if(current!=null){jump(current,m);return;}
                LinearLayout group=ui.box(true);
                JSONObject row=Watch.find(source);
                String engine=row==null?"Agent":row.optString("engine");
                View anchor=null;
                // Render only the selected context, even for a turn with many progress messages.
                for(int j=Math.max(0,index-5);j<Math.min(page.length(),index+15);j++){
                    JSONObject item=page.optJSONObject(j);
                    if(find(item)!=null)continue;
                    View v=ui.messageGroup(item,engine);
                    group.addView(v,-1,-2);
                    if(j==index)anchor=v;
                }
                group.addView(ui.text("以上为历史片段 · 以下为最近消息",12,ui.MUTED,false));
                ui.earlier=group;body.addView(group,0,new LinearLayout.LayoutParams(-1,-2));
                jump(anchor,m);
            });
        }
    }
    View find(JSONObject m){
        if(m==null||m.optString("id").isEmpty())return null;
        for(int i=0;i<body.getChildCount();i++){
            View child=body.getChildAt(i);
            if(child.getTag() instanceof JSONObject&&m.optString("id").equals(((JSONObject)child.getTag()).optString("id")))return child;
        }
        return null;
    }
    void jump(View v,JSONObject m){
        if(body!=ui.body)return;
        View anchor=v==null||v.getParent()==null?find(m):v;
        if(anchor==null){ui.toast("对话已更新，请重新选择");return;}
        ui.followBottom=false;
        ui.latest.setVisibility(View.VISIBLE);
        ui.jumpTarget=anchor;
        ui.scroll.requestLayout();
        android.graphics.drawable.Drawable original=anchor.getBackground();
        anchor.setBackground(ui.bg(ui.MINT,10));
        anchor.postDelayed(()->anchor.setBackground(original),1500);
    }
}
