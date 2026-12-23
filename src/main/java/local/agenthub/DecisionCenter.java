package local.agenthub;

import android.app.AlertDialog;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

final class DecisionCenter {
    final MainActivity ui;
    final TextView pending,done;
    final LinearLayout list;
    final ScrollView scroll;
    boolean history;
    JSONArray last;
    JSONObject delegation;
    int records=-1;
    String busy="";

    DecisionCenter(MainActivity ui){
        this.ui=ui;
        LinearLayout tabs=ui.box(false);
        pending=tab(tabs,false);done=tab(tabs,true);
        ui.page.addView(tabs,-1,-2);ui.divider(ui.page);
        scroll=new ScrollView(ui);list=ui.box(true);scroll.addView(list);
        ui.page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
    }
    TextView tab(LinearLayout tabs,boolean past){
        TextView label=ui.text("",14,ui.INK,true);
        label.setGravity(Gravity.CENTER);label.setMinHeight(ui.dp(48));
        label.setOnClickListener(v->{history=past;last=null;refresh();scroll.scrollTo(0,0);});
        tabs.addView(label,ui.dp(110),-2);
        return label;
    }
    static boolean waiting(MainActivity ui,JSONObject row){
        JSONObject req=row.optJSONObject("request");
        return "wait".equals(row.optString("state"))&&(req==null||!ui.handled.containsKey(req.optString("key")));
    }
    static int count(MainActivity ui){
        JSONArray rows=Watch.rows;
        JSONObject d=Watch.delegation;
        int n=d!=null&&!ui.handled.containsKey(d.optString("key"))?1:0;
        for(int i=0;i<rows.length();i++)if(waiting(ui,rows.optJSONObject(i)))n++;
        return n;
    }
    void refresh(){
        if(last==Watch.rows&&Objects.toString(delegation).equals(Objects.toString(Watch.delegation))&&records==ui.handled.size()&&busy.equals(ui.decisionBusy))return;
        last=Watch.rows;delegation=Watch.delegation;records=ui.handled.size();busy=ui.decisionBusy;
        pending.setText("待处理  "+count(ui));done.setText("已处理  "+records);
        for(TextView label:new TextView[]{pending,done}){
            boolean selected=(label==done)==history;
            label.setSelected(selected);label.setTextColor(selected?ui.ACCENT:ui.MUTED);
            label.setBackgroundColor(selected?ui.MINT:ui.BG);
        }
        list.removeAllViews();
        if(history){
            ArrayList<String> log=new ArrayList<>(ui.handled.values());
            Collections.reverse(log);
            for(String entry:log){ui.block(list,ui.text(entry,15,ui.INK,false));ui.divider(list);}
        }else{
            if(delegation!=null&&!ui.handled.containsKey(delegation.optString("key"))){
                JSONObject target=Watch.find(delegation.optString("candidate"));
                if(delegation.optInt("batch")>1){
                    JSONObject plan=delegation;
                    String key=plan.optString("key");
                    ui.block(list,ui.text("批量委派 · "+plan.optInt("batch")+" 项",15,ui.ACCENT,true));
                    ui.block(list,ui.text(plan.optString("preview"),14,ui.INK,false));
                    list.addView(ui.batchActions(plan,()->submit("dispatch","batch",key,"","","批量委派"),
                        ()->submit("dispatch","dismiss",key,"","","批量委派")),-1,-2);
                    ui.divider(list);
                }else if(target!=null)card(target,delegation,true);
            }
            for(int i=0;i<last.length();i++){
                JSONObject row=last.optJSONObject(i);
                if(waiting(ui,row))card(row,row.optJSONObject("request"),false);
            }
        }
        if(list.getChildCount()==0)ui.block(list,ui.text(history?"本次使用期间暂无处理记录":"暂无待决策事项",15,ui.MUTED,false));
    }
    void card(JSONObject row,JSONObject request,boolean dispatch){
        String id=row.optString("id");
        String key=request==null?"":request.optString("key");
        LinearLayout box=ui.box(true);
        box.setPadding(0,ui.dp(10),0,ui.dp(12));
        String title=ui.displayName(row);
        box.addView(ui.text(title,13,ui.ACCENT,true));
        String text=dispatch?"确认委派给此会话？\n"+request.optString("preview"):request==null?"请在宿主查看待确认事项":request.optString("text");
        String note=clean(text),headline="";
        for(String line:note.split("\n"))if(line.endsWith("？")||line.endsWith("?"))headline=line;
        if(!headline.isEmpty()){
            box.addView(ui.text(headline,16,ui.INK,true));
            int index=note.lastIndexOf(headline);
            note=(note.substring(0,index).trim()+"\n"+note.substring(index+headline.length()).trim()).trim();
        }
        if(!note.isEmpty()){
            TextView detail=ui.text(note,headline.isEmpty()?16:14,headline.isEmpty()?ui.INK:ui.MUTED,false);
            detail.setLineSpacing(ui.dp(3),1);box.addView(detail);
        }
        TextView context=ui.button("查看上下文",ui.ACCENT,ui.BG,()->ui.enter(dispatch?"hub":id));
        context.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);context.setTextSize(14);
        context.setPadding(ui.dp(5),0,ui.dp(10),0);
        box.addView(context);
        if(!key.isEmpty()&&key.equals(busy))box.addView(ui.text("正在提交…",14,ui.ACCENT,false));
        else if(dispatch){
            box.addView(ui.actions("确认委派",()->submit("dispatch",id,key,"","",title),()->submit("dispatch","dismiss",key,"","",title)));
        }else if(request!=null){
            View controls=ui.answerControls(row,request);
            if(controls!=null)box.addView(controls,-1,-2);
            else if("answer".equals(request.optString("kind")))box.addView(ui.button("输入回复",ui.ACCENT,ui.MINT,()->{
                EditText input=ui.field("输入回复");
                new AlertDialog.Builder(ui).setTitle(title).setMessage(text).setView(input)
                    .setNegativeButton("取消",null).setPositiveButton("发送",(d,w)->{
                        String value=input.getText().toString().trim();
                        if(!value.isEmpty())ui.resolve(id,key,"",value);
                    }).show();
            }),-1,-2);
            else box.addView(ui.text("请在宿主确认",14,ui.AMBER,true));
        }
        list.addView(box,-1,-2);ui.divider(list);
    }
    static String clean(String s){return s.replace("**","").replace("`","").trim();}
    void submit(String op,String dest,String key,String choice,String words,String title){
        if(ui.sending||!ui.decisionBusy.isEmpty()){ui.toast("正在提交，请稍候");return;}
        if(key.isEmpty()||ui.handled.containsKey(key))return;
        ui.decisionBusy=key;refresh();
        String server=Servers.active(ui);
        ui.submitter.execute(()->{
            try{
                Api.at(ui,server,"op",op,"id",dest,"key",key,"decision",choice,"text",words);
                ui.runOnUiThread(()->{
                    if(!server.equals(Servers.active(ui)))return;
                    boolean dispatch=op.equals("dispatch");
                    ui.recordDecision(key,title,dispatch,dest,choice,words);
                    if(Watch.instance!=null){Watch.instance.resolved(dispatch?"hub":dest,key);Watch.instance.refresh();}
                    ui.toast("已提交");
                });
            }catch(Exception e){ui.runOnUiThread(()->ui.toast("提交未确认，请核对原会话。"+e.getMessage()));}
            finally{ui.runOnUiThread(()->{ui.decisionBusy="";ui.update();});}
        });
    }
}
