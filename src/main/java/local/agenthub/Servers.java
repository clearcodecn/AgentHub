package local.agenthub;

import android.app.*;
import android.content.*;
import android.text.InputType;
import android.widget.*;
import java.net.URI;
import java.util.*;

final class Servers {
    static final String LAN="https://192.0.2.10:39437/";
    static final String TUNNEL="https://agent.example.invalid/codex";
    static SharedPreferences store(Context c){return c.getSharedPreferences("servers",0);}
    static String active(Context c){
        String url=store(c).getString("active",LAN);
        if("https://old.example.invalid/codex".equals(url))return TUNNEL;
        return "https://legacy.example.invalid/codex".equals(url)?TUNNEL:url;
    }
    static boolean builtIn(String url){return url.equals(LAN)||url.equals(TUNNEL);}
    static String name(Context c,String url){
        return LAN.equals(url)?"局域网":TUNNEL.equals(url)?"内网穿透":store(c).getString("name/"+url,"其他服务端");
    }
    static String alias(Context c,String id){
        String url=active(c);
        return builtIn(url)?id:url+"#"+id;
    }
    static String normalize(String value){
        URI uri=URI.create(value.trim());
        if(!"https".equals(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null||
            uri.getQuery()!=null||uri.getFragment()!=null||uri.getPort()==0||uri.getPort()>65535)
            throw new IllegalArgumentException();
        return uri.toASCIIString();
    }

    final MainActivity ui;
    final SharedPreferences prefs;
    final AlertDialog dialog;
    final LinearLayout panel;
    boolean checking;
    Servers(MainActivity ui){
        this.ui=ui;prefs=store(ui);
        panel=ui.box(true);panel.setPadding(ui.dp(16),0,ui.dp(16),ui.dp(10));
        ScrollView scroll=new ScrollView(ui);scroll.addView(panel);
        dialog=new AlertDialog.Builder(ui).setTitle("服务端").setView(scroll).setNegativeButton("关闭",null).create();
    }
    void show(){
        render();
        dialog.show();
    }
    void render(){
        panel.removeAllViews();
        List<String> urls=new ArrayList<>(Arrays.asList(LAN,TUNNEL));
        for(String key:prefs.getAll().keySet())if(key.startsWith("name/")&&!builtIn(key.substring(5)))urls.add(key.substring(5));
        for(String url:urls){
            boolean current=url.equals(active(ui));
            LinearLayout row=ui.box(false);
            ui.flex(row,ui.text(name(ui,url)+(current?" · 使用中":""),16,current?ui.ACCENT:ui.INK,true));
            if(!builtIn(url))row.addView(ui.button("编辑",ui.MUTED,ui.BG,()->edit(url)));
            TextView action=ui.button(current?"测试":"切换",ui.ACCENT,ui.MINT,()->{});
            action.setOnClickListener(v->check(url,action));
            row.addView(action);ui.block(panel,row);
            ui.block(panel,ui.text(url,13,ui.MUTED,false));ui.divider(panel);
        }
        ui.block(panel,ui.button("＋ 添加服务端",ui.ACCENT,ui.MINT,()->edit(null)));
        ui.block(panel,ui.text("切换前自动测试。仅监听当前服务端，局域网和内网穿透共用本机配对。",13,ui.MUTED,false));
    }
    void check(String url,TextView action){
        if(checking||ui.sending||ui.archiving||ui.picking||ui.listening){ui.toast("请等待当前操作完成");return;}
        checking=true;
        String label=action.getText().toString();
        action.setText("连接中");
        ui.submitter.execute(()->{
            try{
                Api.probe(ui,url);
                ui.runOnUiThread(()->{
                    if(ui.isDestroyed()||!dialog.isShowing())return;
                    if(!url.equals(active(ui))){
                        dialog.dismiss();
                        ui.switchServer(url);
                    }
                    ui.toast(name(ui,url)+"连接正常");
                });
            }catch(Exception e){ui.runOnUiThread(()->{if(dialog.isShowing())ui.toast("连接失败 · "+e.getMessage());});}
            finally{ui.runOnUiThread(()->{checking=false;action.setText(label);});}
        });
    }
    void edit(String old){
        if(checking)return;
        LinearLayout form=ui.box(true);form.setPadding(ui.dp(18),0,ui.dp(18),0);
        EditText title=ui.field("名称"),address=ui.field("https://域名/codex"),secret=ui.field("服务端配对密钥");
        secret.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        for(EditText e:new EditText[]{title,address,secret}){e.setSingleLine();ui.block(form,e);}
        ui.block(form,ui.text("使用 AgentHub 服务端的 HTTPS 完整地址和独立密钥。修改地址时需重新输入密钥。",13,ui.MUTED,false));
        boolean current=active(ui).equals(old);
        if(old!=null){
            title.setText(name(ui,old));address.setText(old);address.setEnabled(!current);
            secret.setHint("留空保留原密钥");
        }
        AlertDialog.Builder builder=new AlertDialog.Builder(ui).setTitle(old==null?"添加服务端":"编辑服务端")
            .setView(form).setPositiveButton("保存",null).setNegativeButton("取消",null);
        if(old!=null&&!current)builder.setNeutralButton("删除",(d,w)->new AlertDialog.Builder(ui)
            .setMessage("移除「"+name(ui,old)+"」及本机保存的密钥？").setNegativeButton("取消",null)
            .setPositiveButton("删除",(a,b)->{prefs.edit().remove("name/"+old).remove("key/"+old).apply();render();}).show());
        AlertDialog editor=builder.show();
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String n=title.getText().toString().trim(),key=secret.getText().toString().trim(),url;
            if(n.isEmpty()||n.length()>24){title.setError("请输入 1 至 24 字名称");return;}
            try{url=normalize(address.getText().toString());}
            catch(Exception e){address.setError("请填写有效的 HTTPS 地址，不含账号、参数或片段");return;}
            if(builtIn(url)||!url.equals(old)&&prefs.contains("name/"+url)){address.setError("地址已存在");return;}
            if(key.isEmpty()&&url.equals(old))key=prefs.getString("key/"+old,"");
            if(!key.matches("[0-9a-f]{64}")){secret.setError("请输入服务端的 64 位十六进制配对密钥");return;}
            SharedPreferences.Editor change=prefs.edit();
            if(old!=null&&!url.equals(old))change.remove("name/"+old).remove("key/"+old);
            change.putString("name/"+url,n).putString("key/"+url,key).apply();
            editor.dismiss();render();
            if(current)ui.switchServer(url);
        });
    }
}
