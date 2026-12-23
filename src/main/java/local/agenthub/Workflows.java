package local.agenthub;

import android.app.Dialog;
import android.view.*;
import android.widget.*;
import org.json.*;

class Workflows {
    final MainActivity ui;
    final Dialog sheet;
    final LinearLayout panel;
    final String source;

    Workflows(MainActivity ui){
        this.ui=ui;source=ui.id;
        sheet=new Dialog(ui);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        panel=ui.box(true);
        panel.setPadding(ui.dp(18),ui.dp(14),ui.dp(18),ui.dp(22));
        ScrollView scroll=new ScrollView(ui);
        scroll.addView(panel);
        sheet.setContentView(scroll);
        Window window=sheet.getWindow();
        window.setGravity(Gravity.BOTTOM);
        window.setBackgroundDrawable(ui.bg(ui.BG,24));
        window.setLayout(-1,-2);
    }
    void title(String text){
        panel.removeAllViews();
        ui.block(panel,ui.text(text,20,ui.INK,true));
    }
    void show(){
        if(ui.sending||ui.listening){ui.toast("请等待当前输入完成");return;}
        title("工作流");
        sheet.show();
        load();
    }
    void rename(){
        JSONObject row=Watch.find(source);
        if(row==null){ui.toast("会话已失效");return;}
        title("重命名会话");
        EditText name=field(row,"title","会话标题");
        name.setSingleLine();name.selectAll();
        ui.block(panel,ui.button("保存标题",ui.ON_ACCENT,ui.ACCENT,()->{
            String value=name.getText().toString().trim();
            if(value.isEmpty()||value.length()>50){name.setError("请输入 1 至 50 字");return;}
            request("rename","正在重命名…",value);
        }));
        ui.block(panel,ui.button("修改语音别名",ui.ACCENT,ui.MINT,()->{sheet.dismiss();ui.alias();}));
        sheet.show();
    }
    void load(){request("workflows","正在读取工作流…","");}
    void request(String op,String label,String data){
        panel.setEnabled(false);
        TextView status=ui.text(label,14,ui.ACCENT,false);
        ui.block(panel,status);
        for(int i=0;i<panel.getChildCount();i++)panel.getChildAt(i).setEnabled(false);
        ui.submitter.execute(()->{
            try{
                boolean naming=op.equals("workflow")||op.equals("rename");
                JSONObject result=op.equals("workflow")?
                    Api.call(ui,"op",op,"id",source,"key","rename-session","decision","manual","text",data):
                    Api.call(ui,"op",op,"id",source,"text",data);
                if(naming&&Watch.instance!=null)Watch.instance.refresh();
                ui.runOnUiThread(()->{
                    if(ui.isDestroyed()||!sheet.isShowing())return;
                    if(!source.equals(ui.id)){sheet.dismiss();return;}
                    panel.setEnabled(true);
                    if(naming){
                        sheet.dismiss();
                        String name=result.optString("name");
                        if(ui.sessionTitle!=null)ui.sessionTitle.setText(String.format(java.util.Locale.ROOT,"%02d · %s",Watch.number(ui,source),name));
                        ui.toast("已重命名 · "+name);
                    }else if(op.equals("draftWorkflow"))preview(result);
                    else if(op.equals("workflows"))list(result.optJSONArray("items"));
                    else{ui.toast("已保存 · "+result.optString("name"));title("工作流");load();}
                });
            }catch(Exception e){ui.runOnUiThread(()->{
                if(!sheet.isShowing())return;
                panel.removeView(status);
                panel.setEnabled(true);
                for(int i=0;i<panel.getChildCount();i++)panel.getChildAt(i).setEnabled(true);
                ui.toast(e.getMessage());
            });}
        });
    }
    void list(JSONArray items){
        title("工作流");
        ui.block(panel,ui.text("点标题查看步骤，手动运行时会带上最近对话和输入框内容。",14,ui.MUTED,false));
        for(int i=0;i<items.length();i++){
            JSONObject item=items.optJSONObject(i);
            LinearLayout row=ui.box(false),info=ui.box(true);
            info.addView(ui.text(item.optString("name"),16,ui.INK,true));
            info.addView(ui.text(item.optString("description"),14,ui.MUTED,false));
            TextView detail=ui.text(item.optString("steps"),14,ui.INK,false);
            detail.setPadding(ui.dp(12),ui.dp(10),ui.dp(12),ui.dp(10));
            detail.setBackground(ui.bg(ui.SURFACE,12));detail.setVisibility(View.GONE);
            info.setOnClickListener(v->detail.setVisibility(detail.isShown()?View.GONE:View.VISIBLE));
            ui.flex(row,info);
            row.addView(ui.button("运行",ui.ON_ACCENT,ui.ACCENT,()->{
                if(!panel.isEnabled()||!sheet.isShowing())return;
                if("rename-session".equals(item.optString("key"))){
                    if(!source.equals(ui.id)||Watch.find(source)==null){ui.toast("请先打开需要重命名的会话");return;}
                    request("workflow","正在识别工单和需求…",ui.input.getText().toString().trim());
                    return;
                }
                sheet.dismiss();
                if(source.equals(ui.id))ui.post("workflow",item.optString("key"),"manual",ui.input.getText().toString().trim());
            }));
            ui.block(panel,row);panel.addView(detail,-1,-2);ui.divider(panel);
        }
        if(items.length()==0)ui.block(panel,ui.text("还没有保存的工作流",15,ui.MUTED,false));
        if(!source.matches("newPi|newCodex|query|newTestQuery"))
            ui.block(panel,ui.button("从当前对话提炼",ui.ACCENT,ui.MINT,this::extract));
    }
    void extract(){
        title("提炼工作流");
        ui.block(panel,ui.text("输入场景关键词，用空格分隔。留空提炼最近的任务。",14,ui.MUTED,false));
        EditText keywords=ui.field("例如  日志排查  超时");
        keywords.setSingleLine();ui.block(panel,keywords);
        ui.block(panel,ui.button("开始提炼",ui.ON_ACCENT,ui.ACCENT,()->request("draftWorkflow","正在提炼步骤和常用决策…",keywords.getText().toString().trim())));
    }
    EditText field(JSONObject draft,String key,String hint){
        ui.block(panel,ui.text(hint,14,ui.MUTED,true));
        EditText e=ui.field(hint);e.setText(draft.optString(key));ui.block(panel,e);return e;
    }
    void preview(JSONObject draft){
        title("检查并保存工作流");
        EditText name=field(draft,"name","标题 · 最多 4 字"),desc=field(draft,"description","适用场景"),steps=field(draft,"steps","执行步骤与默认决策");
        name.setSingleLine();desc.setSingleLine();steps.setMinLines(4);
        ui.block(panel,ui.button("保存工作流",ui.ON_ACCENT,ui.ACCENT,()->{
            String title=name.getText().toString().trim();
            if(title.isEmpty()||title.codePointCount(0,title.length())>4){name.setError("请输入 1 至 4 个字");name.requestFocus();return;}
            try{
                String data=new JSONObject().put("name",name.getText().toString()).put("description",desc.getText().toString())
                    .put("steps",steps.getText().toString()).toString();
                request("saveWorkflow","正在保存…",data);
            }catch(JSONException e){ui.toast(e.getMessage());}
        }));
    }
}
