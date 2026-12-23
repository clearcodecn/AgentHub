package local.agenthub;

import android.content.ClipboardManager;
import android.text.Spanned;
import android.widget.LinearLayout;
import android.widget.TextView;
import io.noties.markwon.core.spans.CodeBlockSpan;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class ChatTest {
    @Test public void orcaListIsSeparateAndSilent() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        JSONObject a=new JSONObject().put("id","normal").put("title","Orca").put("state","idle").put("engine","Codex");
        JSONObject b=new JSONObject().put("id","orca").put("title","Home").put("state","wait").put("engine","Codex");
        Watch.rows=new org.json.JSONArray().put(a);
        Watch.orcaRows=new org.json.JSONArray().put(b);
        ui.home("全部");
        assertEquals(java.util.Collections.singletonList(a),ui.visibleRows);
        assertEquals(0,DecisionCenter.count(ui));
        assertSame(b,Watch.find("orca"));
        ui.home("Orca");
        assertEquals(java.util.Collections.singletonList(b),ui.visibleRows);
        ui.home("Codex");
        assertEquals(java.util.Collections.singletonList(a),ui.visibleRows);
        Watch.orcaRows=new org.json.JSONArray();
    }
    @Test public void conflictDecisionShowsActionBeforeLongDetails() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        String action="请确认放行 1005、1006 冲突并执行两地预发回滚。";
        JSONObject request=new JSONObject().put("kind","answer").put("binary",true).put("key","rollback")
            .put("text","已核对版本。\n冲突工单如下。\n**"+action+"**");
        JSONObject row=new JSONObject().put("id","rollback").put("state","wait").put("request",request);
        Watch.rows=new org.json.JSONArray().put(row);
        ui.enter("rollback");
        ui.showTask(new JSONObject().put("id","rollback").put("state","wait"));
        assertEquals("待决策 · "+action,((TextView)ui.quick.getChildAt(0)).getText());
        LinearLayout buttons=(LinearLayout)ui.quick.getChildAt(1);
        assertEquals("确认",((TextView)buttons.getChildAt(2)).getText());
        assertEquals("取消",((TextView)buttons.getChildAt(0)).getText());
    }
    @Test public void allowOnceChecksRequestWithoutAnotherDialog() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        JSONObject row=new JSONObject().put("id","other").put("state","wait").put("title","测试会话")
            .put("request",new JSONObject().put("key","current").put("kind","approve").put("text","执行命令"));
        Watch.rows=new org.json.JSONArray().put(row);
        LinearLayout buttons=(LinearLayout)ui.answerControls(row,new JSONObject().put("key","expired").put("kind","approve"));
        assertEquals("允许本次",((TextView)buttons.getChildAt(2)).getText());
        buttons.getChildAt(2).performClick();
        assertEquals("问题已变化，未发送",org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
        assertFalse(ui.sending);
    }
    @Test public void deployAndBatchSubmitOnFirstTap() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        int[] taps={0};
        LinearLayout batch=(LinearLayout)ui.batchActions(new JSONObject().put("batch",2),()->taps[0]++,()->fail());
        batch.getChildAt(2).performClick();
        assertEquals(1,taps[0]);
        JSONObject request=new JSONObject().put("kind","answer").put("binary",true)
            .put("key","expired").put("text","确认部署吗？");
        LinearLayout deploy=(LinearLayout)ui.answerControls(new JSONObject().put("id","expired"),request);
        assertEquals("确认部署",((TextView)deploy.getChildAt(2)).getText());
        deploy.getChildAt(2).performClick();
        assertEquals("问题已变化，未发送",org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
        assertFalse(ui.sending);
    }
    @Test public void renameKeepsDraftAndPendingDecision() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        JSONObject row=new JSONObject().put("id","ticket").put("title","工单 #1003").put("state","wait")
            .put("request",new JSONObject().put("key","k").put("kind","answer").put("binary",true)
                .put("text","确认创建该版本并部署吗？"));
        Watch.rows=new org.json.JSONArray().put(row);
        ui.enter("ticket");
        ui.showTask(new JSONObject().put("id","ticket").put("state","wait"));
        LinearLayout controls=(LinearLayout)ui.quick.getChildAt(1);
        assertEquals("取消",((TextView)controls.getChildAt(0)).getText());
        assertEquals("确认部署",((TextView)controls.getChildAt(2)).getText());
        ui.input.setText("草稿");
        Workflows picker=new Workflows(ui){
            @Override void request(String op,String label,String data){
                assertEquals("workflow",op);assertEquals("草稿",data);sheet.dismiss();
            }
        };
        picker.rename();
        assertEquals("工单 #1003",((TextView)picker.panel.getChildAt(2)).getText().toString());
        picker.list(new org.json.JSONArray().put(new JSONObject().put("key","rename-session").put("name","会话命名")));
        ((LinearLayout)picker.panel.getChildAt(2)).getChildAt(1).performClick();
        assertFalse(picker.sheet.isShowing());
        assertEquals("草稿",ui.input.getText().toString());
        assertFalse(ui.sending);
        assertEquals(android.view.View.VISIBLE,ui.quick.getVisibility());
    }
    @Test public void codexPermissionSelectionIsScopedAndNotSavedOnFailure() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        ui.enter("newCodex");
        assertEquals("danger-full-access",ui.codexMode);
        android.widget.RadioGroup group=(android.widget.RadioGroup)ui.body.getChildAt(1);
        group.getChildAt(1).performClick();
        assertEquals("workspace-write",ui.codexMode);
        group.getChildAt(2).performClick();
        assertEquals("danger-full-access",ui.codexMode);
        ui.input.setText("测试");ui.submit();
        ui.submitter.submit(()->{}).get();
        assertFalse(ui.prefs.contains(ui.permissionKey()));
        ui.prefs.edit().putString(ui.permissionKey(),"read-only").apply();
        Servers.store(ui).edit().putString("active",Servers.TUNNEL).apply();
        ui.open("newCodex");assertEquals("read-only",ui.codexMode);
        Servers.store(ui).edit().putString("active","https://example.com/codex").apply();
        ui.open("newCodex");assertEquals("read-only",ui.codexMode);
    }
    @Test public void composerKeepsActionsOutsideAndRestoresExpandedDraft(){
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        LinearLayout bar=(LinearLayout)ui.send.getParent();
        int width=android.view.View.MeasureSpec.makeMeasureSpec(ui.dp(328),android.view.View.MeasureSpec.EXACTLY);
        Runnable layout=()->{
            bar.measure(width,0);bar.layout(0,0,ui.dp(328),bar.getMeasuredHeight());
            assertEquals(ui.dp(48),ui.send.getHeight());
            assertEquals(bar.getHeight(),ui.send.getBottom());
            assertEquals(ui.send.getBottom(),bar.getChildAt(1).getBottom());
            assertTrue(bar.getChildAt(0).getRight()<=bar.getChildAt(1).getLeft());
            assertTrue(bar.getChildAt(1).getRight()<=ui.send.getLeft());
            assertEquals(ui.dp(328),ui.send.getRight());
        };
        ui.input.setText("一行");layout.run();
        assertEquals(android.view.View.GONE,ui.expand.getVisibility());
        ui.input.setText("一行\n第二行");layout.run();
        assertEquals(android.view.View.VISIBLE,ui.expand.getVisibility());
        assertTrue(ui.expand.getWidth()>0);
        assertTrue(ui.input.getRight()<=ui.expand.getLeft());
        ui.expand.performClick();
        android.app.Dialog dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog();
        LinearLayout panel=(LinearLayout)((android.view.ViewGroup)dialog.findViewById(android.R.id.content)).getChildAt(0);
        android.widget.EditText draft=(android.widget.EditText)panel.getChildAt(1);
        assertEquals(ui.input.getText().toString(),draft.getText().toString());
        draft.append("\n第三行");draft.setSelection(2);
        ((LinearLayout)panel.getChildAt(0)).getChildAt(0).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals("一行\n第二行\n第三行",ui.input.getText().toString());
        assertEquals(2,ui.input.getSelectionStart());
        ui.input.setText("短");layout.run();
        assertEquals(android.view.View.GONE,ui.expand.getVisibility());
    }
    @Test public void testQueryAndSelectedSessions() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        ui.create();
        android.app.AlertDialog menu=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("测试环境排查",menu.getListView().getItemAtPosition(3));
        org.robolectric.Shadows.shadowOf(menu).clickOnItem(3);
        assertEquals("newTestQuery",ui.id);
        ui.body.getChildAt(2).performClick();
        assertTrue(ui.input.getText().toString().contains("测试环境或目标 ID"));
        JSONObject a=new JSONObject().put("id","a").put("title","A").put("engine","Codex").put("state","wait").put("time",1);
        JSONObject b=new JSONObject().put("id","b").put("title","B").put("engine","Pi").put("state","run").put("time",2);
        assertFalse(Watch.ended(b,a));
        assertTrue(Watch.ended(b,new JSONObject().put("state","idle")));
        assertFalse(Watch.ended(null,new JSONObject().put("state","idle")));
        Watch.rows=new org.json.JSONArray().put(a).put(b);
        ui.home("置顶");
        ui.togglePin(a);ui.togglePin(b);
        assertEquals(2,ui.adapter.getCount());
        LinearLayout line=((ArchiveDrawer)ui.adapter.getView(0,null,ui.sessions)).line;
        assertTrue(((TextView)((LinearLayout)line.getChildAt(1)).getChildAt(0)).getText().toString().endsWith("B"));
        ui.togglePin(b);assertEquals(1,ui.adapter.getCount());
        ui.home("全部");
        ArchiveDrawer first=(ArchiveDrawer)ui.adapter.getView(0,null,ui.sessions);
        assertEquals("A",((TextView)((LinearLayout)first.line.getChildAt(1)).getChildAt(0)).getText());
        TextView unpin=(TextView)((LinearLayout)first.getChildAt(0)).getChildAt(1);
        assertEquals("取消置顶",unpin.getText());
        assertTrue(unpin.getBackground() instanceof android.graphics.drawable.ColorDrawable);
        assertEquals(ui.PIN,((android.graphics.drawable.ColorDrawable)first.line.getBackground()).getColor());
        assertEquals(2,((LinearLayout)first.getChildAt(0)).getChildCount());
        unpin.performClick();
        assertFalse(ui.pinned(a));
    }
    @Test public void gatewayPasswordOnlyGoesToPairedTunnel() throws Exception {
        android.content.Context c=org.robolectric.RuntimeEnvironment.getApplication();
        java.nio.file.Path file=c.getFilesDir().toPath().resolve("gateway");
        assertThrows(java.io.IOException.class,()->Api.gatewayAuth(c,Servers.TUNNEL));
        java.nio.file.Files.write(file,("a".repeat(64)+"\n").getBytes("UTF-8"));
        try{
            assertNull(Api.gatewayAuth(c,Servers.LAN));
            assertNull(Api.gatewayAuth(c,"https://example.com/codex"));
            String auth=Api.gatewayAuth(c,Servers.TUNNEL);
            assertTrue(auth.startsWith("Basic "));
            assertEquals("agenthub:"+"a".repeat(64),new String(java.util.Base64.getDecoder().decode(auth.substring(6)),"UTF-8"));
        }finally{java.nio.file.Files.deleteIfExists(file);}
    }
    @Test public void liveTunnelProbe() throws Exception {
        org.junit.Assume.assumeTrue("1".equals(System.getenv("AGENTHUB_TEST_TUNNEL")));
        android.content.Context context=org.robolectric.RuntimeEnvironment.getApplication();
        java.nio.file.Path config=java.nio.file.Paths.get(System.getProperty("user.home"),".config","agenthub");
        java.nio.file.Path files=context.getFilesDir().toPath();
        try{
            for(String key:new String[]{"token","gateway"})java.nio.file.Files.copy(config.resolve(key),files.resolve(key));
            Api.probe(context,Servers.TUNNEL);
        }finally{
            for(String key:new String[]{"token","gateway"})java.nio.file.Files.deleteIfExists(files.resolve(key));
        }
    }
    @Test public void switchingHostsIsolatesDraftsAndAliases() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        assertEquals(Servers.LAN,Servers.active(ui));
        ui.input.setText("本机草稿");
        ui.switchServer(Servers.TUNNEL);
        assertEquals("本机草稿",ui.input.getText().toString());
        assertEquals("a",Servers.alias(ui,"a"));
        ui.switchServer("https://example.com/codex");
        assertEquals("",ui.input.getText().toString());
        assertNotEquals("a",Servers.alias(ui,"a"));
        ui.input.setText("另一台");
        ui.switchServer(Servers.LAN);
        assertEquals("本机草稿",ui.input.getText().toString());
        Servers dialog=new Servers(ui);dialog.show();
        assertTrue(dialog.dialog.isShowing());
        dialog.dialog.dismiss();
    }
    @Test public void publicEndpointMigration() throws Exception {
        android.content.Context c=org.robolectric.RuntimeEnvironment.getApplication();
        for(String old:new String[]{"https://legacy.example.invalid/codex","https://old.example.invalid/codex"}){
            Servers.store(c).edit().putString("active",old).apply();
            assertEquals("https://agent.example.invalid/codex",Servers.active(c));
            assertFalse(Servers.builtIn(old));
            assertNull(Api.gatewayAuth(c,old));
        }
        assertNull(Api.gatewayAuth(c,Servers.TUNNEL+".other"));
        assertEquals("session",Servers.alias(c,"session"));
    }
    @Test public void serverUrlAndSignature() throws Exception {
        assertEquals(Servers.TUNNEL,Servers.normalize(" "+Servers.TUNNEL+" "));
        for(String bad:new String[]{"http://host/","https://user@host/","https://host/#fragment","https://host/?token=x","https://host:70000/"})
            assertThrows(IllegalArgumentException.class,()->Servers.normalize(bad));
        assertEquals("123.fcd7f3dcf90c8be9134323dbf8841216eeddb10b8a902d0c2f02b26b97ed8e9a",
                Api.signature("x".repeat(64),"123.","测试".getBytes("UTF-8")));
    }
    @Test public void numbersSurviveSortingRenamesAndHostSwitches() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        JSONObject a=new JSONObject().put("id","aa").put("title","标题").put("engine","Codex");
        JSONObject b=new JSONObject().put("id","bb").put("title","标题").put("engine","Codex");
        Watch.rows=new org.json.JSONArray().put(a).put(b);
        int n=Watch.number(ui,"aa");
        assertNotEquals(n,Watch.number(ui,"bb"));
        assertEquals(n+"号会话，Codex，",Watch.intro(ui,a));
        Watch.rows=new org.json.JSONArray().put(b).put(a);
        a.put("title","新名称");
        ui.home("全部");ui.toggleSearch();ui.query.setText(n+"号");
        assertEquals(1,ui.adapter.getCount());
        assertSame(a,ui.adapter.getItem(0));
        assertEquals(ui.shortNumber(a)+" · 新名称",ui.displayName(a));
        ui.route("切换到"+n+"号");
        assertEquals("aa",ui.id);
        assertEquals(12,MainActivity.spokenNumber("十二号"));
        assertEquals(102,MainActivity.spokenNumber("一百零二号会话"));
        ui.back();ui.route("切换到一号会话");
        assertEquals("aa",ui.id);
        Servers.store(ui).edit().putString("active",Servers.TUNNEL).apply();
        assertEquals(n,Watch.number(ui,"aa"));
        Servers.store(ui).edit().putString("active","https://example.test").apply();
        assertNotEquals(n,Watch.number(ui,"aa"));
    }
    @Test public void listStatusExpiresAndTracksViewedTurns() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        long now=System.currentTimeMillis();
        JSONObject row=new JSONObject().put("id","review").put("time",now-1000);
        assertEquals("执行中",ui.listStatus(row.put("state","run"),now));
        assertEquals("待决策",ui.listStatus(row.put("state","wait"),now));
        assertEquals("",ui.listStatus(row.put("state","archived"),now));
        assertEquals("已停止",ui.listStatus(row.put("state","idle"),now));
        assertEquals("",ui.listStatus(row,now-1000+15*60_000));
        ui.markViewed(row);
        assertEquals("",ui.listStatus(row,now));
        assertEquals("已停止",ui.listStatus(row.put("time",now),now));
        ui.home("全部");
        Watch.rows=new org.json.JSONArray().put(row);ui.list();
        ArchiveDrawer first=(ArchiveDrawer)ui.adapter.getView(0,null,ui.sessions);
        assertEquals("已停止",((TextView)first.line.getChildAt(2)).getText());
        ui.markViewed(row);
        ArchiveDrawer read=(ArchiveDrawer)ui.adapter.getView(0,first,ui.sessions);
        TextView time=(TextView)read.line.getChildAt(2);
        assertEquals(MainActivity.updateTime(now,java.time.LocalDate.now()),time.getText());
        assertNull(time.getCompoundDrawablesRelative()[0]);
    }
    @Test public void idleTimeUsesLocalCalendar(){
        java.time.LocalDate date=java.time.LocalDate.of(2026,12,23);
        long time=date.atTime(9,4).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        assertEquals("09:04",MainActivity.updateTime(time,date));
        assertEquals("昨天",MainActivity.updateTime(time,date.plusDays(1)));
        assertEquals("12-23",MainActivity.updateTime(time,date.plusDays(2)));
        assertEquals("2026-12-23",MainActivity.updateTime(time,date.plusYears(1)));
        assertEquals("",MainActivity.updateTime(0,date));
    }
    @Test public void compactListSearchAndBack() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        Watch.status="";Watch.rows=new org.json.JSONArray();
        for(int i=0;i<100;i++)Watch.rows.put(new JSONObject().put("id","x"+i).put("title","标题"+i).put("state","run"));
        ui.home("全部");
        assertEquals(100,ui.adapter.getCount());
        ui.sessions.measure(android.view.View.MeasureSpec.makeMeasureSpec(1080,1073741824),
            android.view.View.MeasureSpec.makeMeasureSpec(1400,1073741824));
        ui.sessions.layout(0,0,1080,1400);
        assertTrue(ui.sessions.getChildCount()>0&&ui.sessions.getChildCount()<100);
        assertEquals(android.view.View.GONE,ui.status.getVisibility());
        assertEquals(android.view.View.GONE,ui.query.getVisibility());
        ui.toggleSearch();ui.query.setText("标题99");
        assertEquals(1,ui.adapter.getCount());
        ui.enter("newPi");ui.back();
        assertEquals("标题99",ui.query.getText().toString());
        ui.back();assertEquals(100,ui.adapter.getCount());
        ui.chooseFilter();
        org.robolectric.Shadows.shadowOf(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(1);
        assertEquals("执行中",ui.filter);
    }
    @Test public void longPressSelectsByIdAndBackExitsSelection() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        JSONObject a=new JSONObject().put("id","a").put("engine","Codex").put("state","idle");
        JSONObject b=new JSONObject().put("id","b").put("engine","Pi").put("state","idle");
        Watch.rows=new org.json.JSONArray().put(a).put(b);
        ui.home("全部");
        ((ArchiveDrawer)ui.adapter.getView(0,null,ui.sessions)).line.performLongClick();
        assertTrue(ui.batch.selected.contains("a"));
        ui.adapter.getView(1,null,ui.sessions).performClick();
        assertEquals(2,ui.batch.selected.size());
        assertEquals("",ui.id);
        assertNull(ui.batch.skip("a",true));
        assertNull(ui.batch.skip("b",true));
        ui.batch.start(true);
        android.app.AlertDialog prompt=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        String warning=((TextView)prompt.findViewById(android.R.id.message)).getText().toString();
        assertTrue(warning.contains("回收站")&&warning.contains(Watch.number(ui,"b")+"号"));
        prompt.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick();
        assertFalse(ui.archiving);
        assertEquals(2,ui.batch.selected.size());
        assertNull(ui.batch.skip("b",false));
        ui.drafts.put("a","未发送");
        assertNotNull(ui.batch.skip("a",true));
        ui.drafts.clear();a.put("state","wait");
        assertNotNull(ui.batch.skip("a",true));
        Watch.rows=new org.json.JSONArray().put(b).put(a);
        ui.list();ui.adapter.getView(0,null,ui.sessions).performClick();
        assertTrue(ui.batch.selected.contains("a"));
        assertEquals(1,ui.batch.selected.size());
        ui.back();assertTrue(ui.batch.selected.isEmpty());
        assertEquals("",ui.id);
        assertTrue(ui.adapter.getView(0,null,ui.sessions) instanceof ArchiveDrawer);
        ArchiveDrawer drawer=(ArchiveDrawer)ui.adapter.getView(0,null,ui.sessions);
        TextView archive=(TextView)((LinearLayout)drawer.getChildAt(0)).getChildAt(1);
        assertEquals("归档",archive.getText());
        archive.performClick();
        prompt=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(((TextView)prompt.findViewById(android.R.id.message)).getText().toString().contains("回收站"));
        prompt.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick();
        ui.drafts.put("b","未发送");
        ui.batch.toggle("a");ui.batch.toggle("b");
        ui.batch.start(true);
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertFalse(ui.archiving);
        assertTrue(ui.batch.selected.isEmpty());
        String summary=((TextView)ui.batchDialog.findViewById(android.R.id.message)).getText().toString();
        assertTrue(summary.contains("成功 0 / 2")&&summary.contains("待决策")&&summary.contains("草稿"));
        ui.batchDialog.dismiss();
    }
    @Test public void archiveDrawerAndImagePicker() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        assertEquals("图片",((TextView)((LinearLayout)ui.tools.getChildAt(5)).getChildAt(1)).getText().toString());
        ui.pickPhoto();
        assertEquals("image/*",org.robolectric.Shadows.shadowOf(ui).getNextStartedActivity().getType());
        ui.home("全部");
        for(boolean restore:new boolean[]{false,true}){
            ArchiveDrawer drawer=new ArchiveDrawer(ui,ui.box(false),new JSONObject().put("engine","Codex").put("state","idle"),restore);
            LinearLayout track=(LinearLayout)drawer.getChildAt(0);
            assertTrue(track.getChildAt(0).performLongClick());
            TextView delete=(TextView)track.getChildAt(track.getChildCount()-1);
            assertEquals("删除",delete.getText());
            assertTrue(delete.getBackground() instanceof android.graphics.drawable.ColorDrawable);
            delete.performClick();
            android.app.AlertDialog confirm=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(confirm.isShowing());
            confirm.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick();
            assertFalse(ui.archiving);
            assertEquals(restore?"取消归档":"归档",((TextView)track.getChildAt(1)).getText());
        }
    }
    @Test public void workflowPickerSubmitsComposerOnce() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        LinearLayout bar=(LinearLayout)ui.send.getParent();
        assertEquals("工具栏",bar.getChildAt(bar.indexOfChild(ui.send)-1).getContentDescription());
        Workflows picker=new Workflows(ui);
        ui.toggleTools();
        assertEquals(4,ui.tools.getColumnCount());
        assertEquals("发送",ui.send.getContentDescription());
        assertEquals("发送",ui.send.getText().toString());
        ui.send.measure(0,0);
        assertTrue(ui.send.getMeasuredWidth()>ui.send.getMeasuredHeight());
        assertTrue(ui.send.getMeasuredHeight()>=ui.dp(42));
        assertEquals(ui.dp(4),((android.graphics.drawable.GradientDrawable)ui.send.getBackground()).getCornerRadius(),0f);
        assertNull(ui.input.getBackground());
        assertEquals(ui.SURFACE,((android.graphics.drawable.ColorDrawable)ui.tools.getBackground()).getColor());
        ui.tools.measure(android.view.View.MeasureSpec.makeMeasureSpec(1080,android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(900,android.view.View.MeasureSpec.AT_MOST));
        ui.tools.layout(0,0,1080,ui.tools.getMeasuredHeight());
        for(int i=4;i<6;i++){
            LinearLayout cell=(LinearLayout)ui.tools.getChildAt(i);
            android.view.View icon=cell.getChildAt(0),caption=cell.getChildAt(1);
            assertTrue(cell.getWidth()>icon.getWidth());
            assertEquals(icon.getLeft()+icon.getRight(),caption.getLeft()+caption.getRight(),1);
            assertEquals(android.view.Gravity.CENTER,((TextView)caption).getGravity()&android.view.Gravity.CENTER);
        }
        assertEquals("工作流",((TextView)((LinearLayout)ui.tools.getChildAt(4)).getChildAt(1)).getText().toString());
        picker.sheet.show();
        picker.extract();
        assertTrue(picker.panel.getChildAt(2) instanceof android.widget.EditText);
        picker.list(new org.json.JSONArray().put(new JSONObject().put("name","复盘").put("key","review")));
        ui.input.setText("检查单测");
        ((LinearLayout)picker.panel.getChildAt(2)).getChildAt(1).performClick();
        assertFalse(picker.sheet.isShowing());
        assertEquals("正在启动工作流",ui.stage);
        assertEquals("检查单测",ui.outgoing);
        assertEquals(0,ui.input.length());
        ui.submitter.submit(()->{}).get();
    }
    @Test public void backRestoresSourceAndDismissesTools(){
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        ui.home("全部");ui.enter("newCodex");
        ui.toggleTools();ui.back();
        assertEquals("newCodex",ui.id);
        ui.back();assertEquals("",ui.id);
        ui.back();assertEquals("hub",ui.id);
    }
    @Test public void resolvedAlertCannotReplayOrMuteAnotherSession() throws Exception {
        Watch watch=Robolectric.buildService(Watch.class).get();
        java.lang.reflect.Field field=Watch.class.getDeclaredField("notices");
        android.app.NotificationManager notices=watch.getSystemService(android.app.NotificationManager.class);
        field.setAccessible(true);field.set(watch,notices);
        JSONObject question=new JSONObject().put("kind","answer");
        watch.alert("a","k1","会话A","确认",question);
        watch.alert("b","k2","会话B","确认",question);
        watch.resolved("a","k1");
        watch.alert("a","k1","会话A","确认",question);
        watch.alert("a","pending/a","会话A","确认",null);
        assertEquals(1,notices.getActiveNotifications().length);
        assertEquals("b",notices.getActiveNotifications()[0].getTag());
        JSONObject run=new JSONObject().put("state","run"),idle=new JSONObject().put("state","idle");
        assertFalse(watch.silenceEnd("b",run,idle));
        assertTrue(watch.silenceEnd("a",run,idle));
        assertFalse(watch.silenceEnd("a",run,idle));
        watch.alert("a","k3","会话A","新问题",question);
        assertEquals(2,notices.getActiveNotifications().length);
    }
    @Test public void missingHeadsetDoesNotConsumeVoiceReminder(){
        Watch watch=Robolectric.buildService(Watch.class).get();
        try{
            java.lang.reflect.Field notices=Watch.class.getDeclaredField("notices");
            notices.setAccessible(true);notices.set(watch,watch.getSystemService(android.app.NotificationManager.class));
            watch.alert("a","key","等待确认","需要确认",null);
            watch.alert("a","key","等待确认","需要确认",null);
        }catch(Exception e){throw new AssertionError(e);}
        assertFalse(watch.spoken.containsKey("a"));
    }
    @Test public void submissionImmediatelyLeavesComposerAndPreservesNewDraft() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        ui.input.setText("工单 1001");
        ui.submit();
        assertTrue(ui.sending);
        assertEquals("",ui.input.getText().toString());
        assertEquals("工单 1001",ui.outgoing);
        ui.input.setText("下一条");
        ui.submitter.submit(()->{}).get();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertFalse(ui.sending);
        assertEquals("工单 1001\n下一条",ui.input.getText().toString());
    }
    @Test public void showLatestMessageThroughDelayedSync() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        ui.unconfirmed.put("hub","确认");
        org.json.JSONArray chat=new org.json.JSONArray();
        ui.chat(null,chat);
        assertEquals("确认",((TextView)ui.body.getChildAt(0)).getText().toString());
        chat.put(new JSONObject().put("who","我").put("text","确认"));
        ui.chat(null,chat);
        assertTrue(ui.unconfirmed.isEmpty());
        assertEquals(1,ui.body.getChildCount());
        JSONObject task=new JSONObject().put("state","run").put("label","执行命令").put("started",System.currentTimeMillis()-10000);
        ui.showTask(task);
        assertEquals(android.view.View.VISIBLE,ui.activity.getVisibility());
        assertEquals(ui.page,ui.activity.getParent());
        assertEquals(ui.dp(3),ui.activity.getLayoutParams().height);
        assertEquals("执行命令",ui.status.getText().toString());
        ui.live=ui.text("发布中",16,ui.INK,false);
        ui.block(ui.body,ui.live);
        ui.chat(null,chat);
        assertNotNull(ui.live);
        ui.chat(null,chat.put(new JSONObject().put("who","Codex").put("text","发布中")));
        assertNull(ui.live);
        assertEquals(2,ui.body.getChildCount());
        ui.showTask(task.put("state","done").put("label","本轮已结束"));
        assertEquals(android.view.View.GONE,ui.activity.getVisibility());
    }
    @Test public void inputHistoryJumpsToExactRepeatedMessageAndLoadsEarlierContext() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        ui.body.removeAllViews();
        JSONObject first=new JSONObject().put("who","我").put("text","继续").put("id","a");
        JSONObject answer=new JSONObject().put("who","Agent").put("text","回答").put("id","b");
        JSONObject last=new JSONObject().put("who","我").put("text","继续").put("id","c");
        ui.message(first,"Codex");ui.message(answer,"Codex");ui.message(last,"Codex");
        for(int i=0;i<10;i++)ui.message(answer,"Codex");
        InputHistory menu=new InputHistory(ui);
        assertEquals(2,menu.entries.getCount());
        menu.jumps.get(0).run();
        assertSame(ui.body.getChildAt(2),ui.jumpTarget);
        assertFalse(ui.followBottom);
        int exact=android.view.View.MeasureSpec.EXACTLY;
        ui.scroll.measure(android.view.View.MeasureSpec.makeMeasureSpec(680,exact),android.view.View.MeasureSpec.makeMeasureSpec(400,exact));
        ui.scroll.layout(0,0,680,400);
        assertEquals(ui.body.getChildAt(2).getTop()-ui.dp(8),ui.scroll.getScrollY());
        JSONObject old=new JSONObject().put("who","我").put("id","old").put("text","较早消息");
        menu.append(new org.json.JSONArray().put(old).put(first));
        assertEquals(3,menu.entries.getCount());
        menu.jumps.get(2).run();
        assertSame(ui.earlier.getChildAt(0),ui.jumpTarget);
        assertEquals(2,ui.earlier.getChildCount());
        ui.bottom();assertNull(ui.earlier);assertTrue(ui.followBottom);
        menu.dialog.dismiss();
    }
    @Test public void voiceKeepsDraftAndDoesNotSend() {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        ui.input.setText("请排查");
        ui.route("订单接口");
        assertEquals("请排查订单接口",ui.input.getText().toString());
        assertFalse(ui.sending);
        ui.route("线上排查");
        assertEquals("query",ui.id);
    }
    @Test public void keepScreenOnAndFollowStreamingLayout() {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        assertTrue((ui.getWindow().getAttributes().flags & android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)!=0);
        TextView output=ui.text("第一行",16,ui.INK,false);
        ui.block(ui.body,output);
        int w=android.view.View.MeasureSpec.makeMeasureSpec(720,android.view.View.MeasureSpec.EXACTLY);
        int h=android.view.View.MeasureSpec.makeMeasureSpec(1400,android.view.View.MeasureSpec.EXACTLY);
        for(int i=0;i<3;i++){
            output.append("\n流式回复".repeat(55));
            ui.page.measure(w,h);ui.page.layout(0,0,720,1400);
            assertTrue(ui.scroll.getScrollY()>0);
            assertTrue(ui.atBottom());
        }
        ui.followBottom=false;
        ui.scroll.scrollTo(0,50);
        output.append("\n更多内容".repeat(15));
        ui.page.measure(w,h);ui.page.layout(0,0,720,1400);
        assertEquals(50,ui.scroll.getScrollY());
    }
    @Test public void quickDecisionOnlyForBinaryRequests() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        JSONObject request=new JSONObject().put("kind","answer").put("text","是否继续？").put("key","k");
        JSONObject row=new JSONObject().put("id","example").put("title","订单").put("request",request);
        ui.showDecision(row);
        assertEquals(android.view.View.VISIBLE,ui.quick.getVisibility());
        assertEquals(1,ui.quick.getChildCount());
        assertTrue(((TextView)ui.quick.getChildAt(0)).getText().toString().contains("待回复"));
        request.put("binary",true);
        ui.showDecision(row);
        LinearLayout buttons=(LinearLayout)ui.quick.getChildAt(1);
        assertEquals("取消",((TextView)buttons.getChildAt(0)).getText());
        assertEquals("确认",((TextView)buttons.getChildAt(2)).getText());
        buttons.getChildAt(2).performClick();
        assertFalse(ui.sending);
    }
    @Test public void longPressSharesOnlySelectedMessage() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        String raw="**测试**\nhttps://example.org/test\n`code`";
        String[] targets={"com.alibaba.android.rimet","com.tencent.mm"};
        for(int i=0;i<2;i++){
            LinearLayout group=ui.messageGroup(new JSONObject().put("who",i==0?"Agent":"我").put("text",raw),"Codex");
            android.view.View view=i==0?group.getChildAt(1):((LinearLayout)group.getChildAt(0)).getChildAt(1);
            assertTrue(view.performLongClick());
            android.app.AlertDialog menu=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            org.robolectric.Shadows.shadowOf(menu).clickOnItem(i);
            android.content.Intent share=org.robolectric.Shadows.shadowOf(ui).getNextStartedActivity();
            assertEquals(android.content.Intent.ACTION_SEND,share.getAction());
            assertEquals(targets[i],share.getPackage());
            assertEquals("text/plain",share.getType());
            assertEquals(raw,share.getStringExtra(android.content.Intent.EXTRA_TEXT));
            assertEquals(1,share.getExtras().size());
        }
    }
    @Test public void markdownAndCopy() throws Exception {
        MainActivity ui=Robolectric.buildActivity(MainActivity.class).create().get();
        String source="## 标题\n\n**完成**\n\n- 列表\n\n```sh\n    echo ok\n```";
        ui.body.removeAllViews();
        ui.message(new JSONObject().put("who","Agent").put("text",source),"Codex");
        LinearLayout group=(LinearLayout)ui.body.getChildAt(0);
        LinearLayout tools=(LinearLayout)group.getChildAt(0);
        TextView view=(TextView)group.getChildAt(1);
        Spanned text=(Spanned)view.getText();
        assertTrue(text.toString().contains("标题"));
        assertFalse(text.toString().contains("**"));
        assertEquals(1,text.getSpans(0,text.length(),CodeBlockSpan.class).length);
        ClipboardManager clipboard=ui.getSystemService(ClipboardManager.class);
        tools.getChildAt(2).performClick();
        assertEquals(source,clipboard.getPrimaryClip().getItemAt(0).getText().toString());
        tools.getChildAt(3).performClick();
        assertEquals("    echo ok",clipboard.getPrimaryClip().getItemAt(0).getText().toString());
        ui.message(new JSONObject().put("who","调度").put("text","|项目|状态|\n|---|---|\n|A|完成|"),"调度");
        assertEquals(2,ui.body.getChildCount());
        LinearLayout table=(LinearLayout)ui.body.getChildAt(1);
        assertFalse(((TextView)table.getChildAt(1)).getText().toString().contains("|---|"));
    }
}
