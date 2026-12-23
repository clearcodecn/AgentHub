package local.agenthub;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,qualifiers="w360dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DesignTest {
    void layout(MainActivity ui,String name)throws Exception{
        int w=ui.dp(360),h=ui.dp(760);
        ui.page.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        ui.page.layout(0,0,w,h);
        if(System.getenv("HUB_PREVIEW")!=null){
            Bitmap bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            ui.page.draw(new Canvas(bmp));
            try(java.io.FileOutputStream f=new java.io.FileOutputStream(System.getenv("HUB_PREVIEW")+"/"+name+(ui.BG==Color.WHITE?"":"-dark")+".png")){bmp.compress(Bitmap.CompressFormat.PNG,100,f);}
        }
    }
    @Test public void enlargedTypeAndLandscape()throws Exception{
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        ui.home("全部");
        android.content.res.Configuration cfg=new android.content.res.Configuration(ui.getResources().getConfiguration());
        cfg.fontScale=1.5f;
        ui.getResources().updateConfiguration(cfg,ui.getResources().getDisplayMetrics());
        ui.enter("newCodex");
        for(int[] size:new int[][]{{320,700},{760,360}}){
            ui.page.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(size[0]),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(ui.dp(size[1]),View.MeasureSpec.EXACTLY));
            ui.page.layout(0,0,ui.dp(size[0]),ui.dp(size[1]));
            assertTrue(ui.scroll.getHeight()>0);
            assertTrue(ui.input.getWidth()>0);
            assertEquals(ui.dp(48),ui.send.getHeight());
            assertEquals(ui.dp(56),ui.send.getWidth());
            assertEquals(1,ui.send.getLineCount());
            assertEquals(0,ui.send.getLayout().getEllipsisCount(0));
        }
    }
    @Test public void delegateBadgeAndStaleReply()throws Exception{
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        JSONObject item=new JSONObject().put("id","demo").put("state","idle").put("engine","Codex").put("title","示例");
        Watch.rows=new JSONArray().put(item);
        Watch.delegation=new JSONObject().put("candidate","demo").put("key","candidate-key");
        try{
            ui.home("待决策");
            assertEquals("1",ui.decisionCount.getText());
            assertEquals(2,ui.center.list.getChildCount());
            ui.resolve("demo","expired","","确认");
            assertTrue(ui.decisionBusy.isEmpty());assertFalse(ui.sending);
            ui.recordDecision("candidate-key","示例",true,"dismiss","","");ui.update();
            assertEquals(View.GONE,ui.decisionCount.getVisibility());
            assertEquals("已处理  1",ui.center.done.getText());
        }finally{Watch.delegation=null;}
    }
    @Test @Config(qualifiers="w360dp-h760dp-night-xhdpi")
    public void brightInSystemNightMode()throws Exception{navAndDecisionCards();}
    @Test public void navAndDecisionCards()throws Exception{
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        assertEquals(Color.WHITE,ui.BG);
        ui.page.setPadding(ui.dp(16),ui.dp(6),ui.dp(16),ui.dp(6));
        JSONObject question=new JSONObject().put("key","issue").put("kind","answer").put("binary",true)
            .put("text","核对版本 m-v1.20.0.beta1，国内 示例 testing。\n确认创建该版本并部署吗？");
        JSONObject row=new JSONObject().put("id","q").put("engine","Codex").put("state","wait").put("project","国内测试发布").put("title","#1003 - HT340").put("request",question);
        JSONObject second=new JSONObject().put("id","p").put("engine","Pi").put("state","wait").put("project","通知")
            .put("title","#1004 - 海外测试发布").put("request",new JSONObject().put("kind","answer").put("key","pick").put("text","通知哪位联系人？").put("options",new JSONArray().put("小李").put("小周").put("两位")));
        Watch.status="";Watch.rows=new JSONArray().put(row).put(second);
        String[] titles={"#1001 - QY1230","支付回调超时排查","渠道版本差异核对","登录态失效问题","#2105 - bsq230","退款消息幂等处理","订单日志查询","测试环境配置整理","用户反馈归类","工作流命名优化"};
        String[] projects={"订单详情","PaymentService","客户端","AccountService","音频组件","OrderService","线上排查","运维工具","客户端","AgentHub"};
        for(int i=0;i<titles.length;i++)Watch.rows.put(new JSONObject().put("id","r"+i).put("engine",i%3==1?"Pi":"Codex")
            .put("state",i<3?"run":"idle").put("title",titles[i]).put("time",i==3?System.currentTimeMillis():0).put("project",projects[i]));
        ui.navigation.getChildAt(0).performClick();ui.togglePin(row);
        layout(ui,"list");
        assertEquals("2",ui.decisionCount.getText());
        assertEquals(3,ui.navigation.getChildCount());
        assertTrue(ui.sessions.getHeight()>ui.dp(530));
        ui.navigation.getChildAt(2).performClick();
        layout(ui,"decisions");
        DecisionCenter center=ui.center;
        LinearLayout first=(LinearLayout)center.list.getChildAt(0);
        assertEquals(5,((LinearLayout)((LinearLayout)center.list.getChildAt(2)).getChildAt(3)).getChildCount());
        View deploy=((LinearLayout)first.getChildAt(first.getChildCount()-1)).getChildAt(2);
        assertEquals("确认部署",((android.widget.TextView)deploy).getText());
        View stop=ui.answerControls(row,new JSONObject().put("kind","blocked").put("key","blocked/t"));
        assertEquals("停止本轮",((android.widget.TextView)stop).getText());
        stop.performClick();
        android.app.AlertDialog interrupt=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(interrupt.isShowing());interrupt.getButton(-2).performClick();
        assertFalse(ui.handled.containsKey("blocked/t"));
        first.getChildAt(first.getChildCount()-2).performClick();assertEquals("q",ui.id);
        ui.showTask(new JSONObject().put("state","wait").put("id","q").put("steps",new JSONArray().put("执行命令 · 已完成").put("修改文件 · 已完成")));
        ui.chat(row,new JSONArray().put(new JSONObject().put("who","我").put("text","请先核对测试环境和版本。")).put(new JSONObject().put("who","Agent").put("text","已核对国内测试构建。\n\n**发布范围**\n\n"+question.getString("text"))));
        layout(ui,"chat");
        assertNull(ui.navigation);assertTrue(ui.quick.getHeight()>0);
        LinearLayout steps=(LinearLayout)ui.body.getChildAt(1);
        assertEquals(View.GONE,steps.getChildAt(1).getVisibility());
        steps.getChildAt(0).performClick();assertEquals(View.VISIBLE,steps.getChildAt(1).getVisibility());
        assertEquals(0,ui.send.getLayout().getEllipsisCount(0));
        assertTrue(ui.scroll.getHeight()>ui.dp(380));
        ui.back();assertNotNull(ui.center);
        ui.handled.put("issue","已处理");ui.update();
        assertEquals("1",ui.decisionCount.getText());
        ui.center.done.performClick();assertTrue(ui.center.history);
        ui.navigation.getChildAt(1).performClick();assertEquals("hub",ui.id);
        ui.showTask(new JSONObject().put("state","wait").put("key","batch-key").put("batch",2).put("preview","A · 修复登录\nB · 修复支付"));
        assertTrue(((android.widget.TextView)ui.quick.getChildAt(0)).getText().toString().contains("B · 修复支付"));
        View batch=((LinearLayout)ui.quick.getChildAt(1)).getChildAt(2);
        assertEquals("批量委派 2 项",((android.widget.TextView)batch).getText());
        assertFalse(ui.handled.containsKey("batch-key"));
    }
}
