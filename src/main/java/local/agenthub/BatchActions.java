package local.agenthub;

import android.app.AlertDialog;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.JSONObject;

final class BatchActions extends LinearLayout {
    final MainActivity ui;
    final Set<String> selected=new LinkedHashSet<>();
    final TextView count;
    BatchActions(MainActivity ui){
        super(ui);this.ui=ui;
        setGravity(Gravity.CENTER_VERTICAL);
        count=ui.text("",14,ui.INK,true);
        ui.flex(this,count);
        addView(ui.button("取消",ui.MUTED,ui.BG,this::clear));
        addView(ui.button("归档",ui.ACCENT,ui.MINT,()->start(true)));
        addView(ui.button("一键修改标题",ui.ON_ACCENT,ui.ACCENT,()->start(false)));
        setVisibility(GONE);
    }
    void toggle(String id){
        if(!selected.add(id))selected.remove(id);
        update();
    }
    void clear(){selected.clear();update();}
    void update(){
        count.setText("已选 "+selected.size());
        setVisibility(selected.isEmpty()?GONE:VISIBLE);
        ui.page.requestApplyInsets();
        ui.adapter.notifyDataSetChanged();
    }
    void bind(LinearLayout line,String id){
        boolean checked=selected.contains(id);
        CheckBox mark=new CheckBox(ui);
        mark.setChecked(checked);mark.setClickable(false);mark.setFocusable(false);
        mark.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        line.addView(mark,0,new LayoutParams(ui.dp(36),ui.dp(36)));
        line.setSelected(checked);line.setBackgroundColor(checked?ui.MINT:ui.BG);
        line.setOnClickListener(v->toggle(id));
        line.setOnLongClickListener(v->{toggle(id);return true;});
    }
    String skip(String id,boolean archive){
        JSONObject row=Watch.find(id);
        if(row==null)return "会话已失效";
        if(!archive)return null;
        if(!"Codex".equals(row.optString("engine"))&&!"Pi".equals(row.optString("engine")))return "该会话不支持归档";
        if(!"idle".equals(row.optString("state")))return "执行中或待决策";
        return ui.hasDraft(id)?"有未发送的草稿":null;
    }
    void start(boolean archive){
        if(ui.archiving||selected.isEmpty())return;
        ArrayList<String> ids=new ArrayList<>(selected);
        Map<String,String> trash=new LinkedHashMap<>();
        if(archive)for(String id:ids){
            JSONObject row=Watch.find(id);
            if(row!=null&&"Pi".equals(row.optString("engine"))&&skip(id,true)==null)
                trash.put(id,row.optString("time"));
        }
        if(trash.isEmpty()){execute(ids,archive,trash);return;}
        StringJoiner numbers=new StringJoiner("、");
        for(String id:trash.keySet())numbers.add(Watch.number(ui,id)+"号");
        new AlertDialog.Builder(ui).setTitle("归档所选会话？")
            .setMessage("Pi 会话（"+numbers+"）将移入宿主回收站，无法在 App 内取消归档。Codex 会话正常归档。")
            .setNegativeButton("取消",null).setPositiveButton("确认",(d,w)->{
                if(ui.batch==this)execute(ids,true,trash);
            }).show();
    }
    void execute(List<String> ids,boolean archive,Map<String,String> trash){
        String source=Servers.active(ui),action=archive?"归档":"修改标题";
        StringBuilder errors=new StringBuilder();
        AlertDialog dialog=new AlertDialog.Builder(ui).setTitle("批量"+action).setMessage("准备中…")
            .setCancelable(false).setNegativeButton("停止",null).show();
        ui.batchDialog=dialog;
        dialog.setOnDismissListener(d->ui.batchDialog=null);
        ui.archiving=true;
        clear();
        class Batch implements Runnable {
            int index,ok;
            boolean stopped;
            public void run(){
                if(ui.isDestroyed())return;
                if(stopped||index==ids.size()||!source.equals(Servers.active(ui))){
                    ui.archiving=false;
                    if(Watch.instance!=null)Watch.instance.refresh();
                    dialog.setMessage("成功 "+ok+" / "+ids.size()+(index<ids.size()?"，未处理 "+(ids.size()-index):"")+errors);
                    TextView done=dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
                    done.setText("完成");done.setEnabled(true);done.setOnClickListener(v->dialog.dismiss());
                    dialog.setCancelable(true);
                    return;
                }
                String id=ids.get(index++);
                String label=Watch.number(ui,id)+"号";
                String reason=skip(id,archive);
                String time=trash.get(id);
                if(archive&&reason==null&&id.startsWith("p:")&&(time==null||time.isEmpty()))reason="会话已变化，请重新选择";
                if(reason!=null){
                    errors.append("\n").append(label).append(" · ").append(reason);
                    ui.getMainExecutor().execute(this);return;
                }
                dialog.setMessage("正在"+action+"  "+index+" / "+ids.size()+"\n"+label+"会话");
                ui.submitter.execute(()->{
                    try{
                        if(time!=null){
                            if(!id.startsWith("p:"))throw new IllegalArgumentException("Pi 会话编号无效");
                            Api.at(ui,source,"op","delete","id",id,"decision","delete","key",time);
                            ui.runOnUiThread(()->{if(source.equals(Servers.active(ui)))ui.forgetSession(id);});
                        }else if(archive)Api.at(ui,source,"op","archive","id",id);
                        else Api.at(ui,source,"op","workflow","id",id,"key","rename-session","decision","manual","text","");
                        ok++;
                    }catch(Exception e){errors.append("\n").append(label).append(" · ").append(e.getMessage());}
                    ui.runOnUiThread(this);
                });
            }
        }
        Batch batch=new Batch();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v->{
            batch.stopped=true;v.setEnabled(false);dialog.setMessage("当前会话处理完后停止");
        });
        batch.run();
    }
}
