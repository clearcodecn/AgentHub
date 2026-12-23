package local.agenthub;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import android.window.OnBackInvokedDispatcher;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import io.noties.markwon.*;
import io.noties.markwon.core.MarkwonTheme;
import org.commonmark.node.*;
import io.noties.markwon.ext.tables.TablePlugin;
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin;
import io.noties.markwon.ext.tasklist.TaskListPlugin;

public class MainActivity extends Activity {
    int BG, SURFACE, INK, MUTED, ACCENT, MINT, ON_ACCENT, AMBER, PEACH, RED, LINE, PIN;
    void loadPalette(){
        BG=getColor(R.color.bg);
        SURFACE=getColor(R.color.surface);
        INK=getColor(R.color.ink);
        MUTED=getColor(R.color.muted);
        ACCENT=getColor(R.color.accent);
        MINT=getColor(R.color.mint);
        ON_ACCENT=getColor(R.color.on_accent);
        AMBER=getColor(R.color.amber);
        PEACH=getColor(R.color.peach);
        RED=getColor(R.color.red);
        LINE=getColor(R.color.line);
        PIN=getColor(R.color.pin);
    }
    LinearLayout quick;
    String decisionBusy="";
    void recordDecision(String key,String title,boolean dispatch,String dest,String choice,String words){
        String result=words;
        if(dispatch)result=dest.equals("dismiss")?"已取消委派":"已委派";
        else if(choice.equals("accept"))result="允许本次";
        else if(choice.equals("decline"))result="已拒绝";
        else if(choice.equals("interrupt"))result="已请求停止本轮";
        handled.put(key,title+"\n"+result);
    }
    LinearLayout actions(String label,Runnable yes,Runnable no){
        LinearLayout controls=box(false);
        controls.addView(button("取消",INK,SURFACE,no),new LinearLayout.LayoutParams(0,-2,1));
        controls.addView(new View(this),dp(10),1);
        controls.addView(button(label,ON_ACCENT,ACCENT,yes),new LinearLayout.LayoutParams(0,-2,1.4f));
        return controls;
    }
    View batchActions(JSONObject plan,Runnable yes,Runnable no){
        String label="批量委派 "+plan.optInt("batch")+" 项";
        return actions(label,yes,no);
    }
    void decisionButtons(String title,Runnable yes,Runnable no){
        showPrompt(title,actions("确认委派",yes,no));
    }
    void showPrompt(String title,View controls){
        quick.removeAllViews();
        TextView prompt=text(title,15,AMBER,true);prompt.setMaxLines(3);prompt.setEllipsize(TextUtils.TruncateAt.END);
        prompt.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("待决策").setMessage(title).setPositiveButton("关闭",null).show());
        quick.addView(prompt,-1,-2);quick.addView(controls,-1,-2);quick.setVisibility(View.VISIBLE);
    }
    View answerControls(JSONObject row,JSONObject q){
        String dest=row.optString("id"),key=q.optString("key"),kind=q.optString("kind");
        if("blocked".equals(kind))return button("停止本轮",RED,SURFACE,()->
            new AlertDialog.Builder(this).setTitle("停止本轮？")
                .setMessage(Watch.numbered(this,row)+"\n停止当前任务，不批准操作，也不会撤销已完成的改动。停止后可在原会话发送消息，或在会话列表左滑删除。")
                .setNegativeButton("取消",null).setPositiveButton("停止本轮",(d,w)->resolve(dest,key,"interrupt","")).show());
        if("approve".equals(kind))
            return actions("允许本次",()->resolve(dest,key,"accept",""),()->resolve(dest,key,"decline",""));
        if(!"answer".equals(kind))return null;
        if(q.optBoolean("binary")){
            String text=DecisionCenter.clean(q.optString("text"));
            boolean deploy=text.matches("(?s).*(确认|是否|允许|继续)[^。！？?\n]{0,50}(部署|发布)[^。！？?\n]{0,16}[？?].*");
            return actions(deploy?"确认部署":"确认",()->resolve(dest,key,"","确认"),()->resolve(dest,key,"","取消"));
        }
        JSONArray options=q.optJSONArray("options");
        if(options==null||options.length()==0)return null;
        String[] labels=new String[options.length()];
        boolean compact=labels.length<=3;
        for(int i=0;i<labels.length;i++){labels[i]=options.optString(i);if(labels[i].length()>5)compact=false;}
        if(!compact)return button("选择回复",ACCENT,MINT,()->new AlertDialog.Builder(this)
            .setTitle(Watch.numbered(this,row)).setItems(labels,(d,i)->resolve(dest,key,"",labels[i])).show());
        LinearLayout choices=box(false);
        for(String label:labels){
            if(choices.getChildCount()>0)choices.addView(new View(this),dp(6),1);
            choices.addView(button(label,ACCENT,MINT,()->resolve(dest,key,"",label)),new LinearLayout.LayoutParams(0,-2,1));
        }
        return choices;
    }
    void showDecision(JSONObject row){
        if(row==null||sending)return;
        JSONObject q=row.optJSONObject("request");
        if(q==null||handled.containsKey(q.optString("key")))return;
        String dest=row.optString("id");
        View controls=answerControls(row,q);
        String text=DecisionCenter.clean(q.optString("text"));
        if(controls!=null){
            String title=text;
            for(String line:text.split("\n"))if(line.endsWith("？")||line.endsWith("?")||line.trim().startsWith("请确认"))title=line.trim();
            showPrompt("待决策 · "+(id.equals("hub")?shortNumber(row)+"号 · ":"")+title,controls);
        }else if("answer".equals(q.optString("kind"))){
            quick.removeAllViews();
            TextView ask=text("待回复 · "+text,15,AMBER,true);
            ask.setMaxLines(3);ask.setEllipsize(TextUtils.TruncateAt.END);
            ask.setBackground(bg(PEACH,8));
            ask.setOnClickListener(v->{
                if(!dest.equals(id))enter(dest);
                input.requestFocus();
                getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(input,0);
            });
            block(quick,ask);quick.setVisibility(View.VISIBLE);
        }
    }
    void resolve(String dest,String key,String decision,String words){
        JSONObject current=Watch.find(dest);
        JSONObject req=current==null?null:current.optJSONObject("request");
        if(req==null||!key.equals(req.optString("key"))){
            toast("问题已变化，未发送");update();return;
        }
        if(handled.containsKey(key)||!decisionBusy.isEmpty())return;
        if(center!=null){center.submit("resolve",dest,key,decision,words,displayName(current));return;}
        if(!id.isEmpty())postTo("resolve",key,decision,words,dest,true);
    }
    ProgressBar activity;
    TextView latest;
    JSONObject task;
    String statusInfo="";
    void addProgress(){
        activity=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        activity.setIndeterminate(true);
        activity.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        activity.setVisibility(View.GONE);
        LinearLayout.LayoutParams strip=new LinearLayout.LayoutParams(-1,dp(3));
        strip.setMargins(-dp(16),0,-dp(16),0);
        page.addView(activity,strip);
    }
    void showTask(JSONObject data){
        task=data;
        quick.setVisibility(View.GONE);
        if(data!=null&&"wait".equals(data.optString("state"))){
            JSONObject row=Watch.find(data.optString("id"));
            showDecision(row);
            String key=data.optString("key");
            JSONObject candidate=Watch.find(data.optString("candidate"));
            if(!key.isEmpty()&&!handled.containsKey(key)&&data.optInt("batch")>1){
                showPrompt("委派前请核对目标和任务\n"+data.optString("preview"),batchActions(data,
                    ()->post("dispatch",key,"batch",""),()->post("dispatch",key,"dismiss","")));
            }else if(!key.isEmpty()&&!handled.containsKey(key)&&candidate!=null&&!"wait".equals(candidate.optString("state"))){
                String destination=candidate.optString("id");
                decisionButtons("委派给 "+Watch.numbered(this,candidate)+"？\n"+data.optString("preview"),
                    ()->post("dispatch",key,destination,""),()->post("dispatch",key,"dismiss",""));
            }
        }
        String state=data==null?"":data.optString("state");
        if("run".equals(state)){
            String label=data.optString("label","执行中");
            if(id.equals("hub")&&Watch.find(data.optString("id"))!=null)
                label=Watch.number(this,data.optString("id"))+"号 · "+label;
            displayStage(label);
        }else{
            activity.setVisibility(View.GONE);
            if(!listening)status.setText(statusInfo);
            if(!listening&&(state.equals("error")||state.equals("offline")))
                status.setText(data.optString("label")+" · "+data.optString("detail"));
        }
    }
    LinearLayout earlier;
    View jumpTarget;
    void clearEarlier(){
        if(earlier!=null)body.removeView(earlier);
        earlier=null;jumpTarget=null;
    }
    boolean followBottom=true;
    void bottom(){
        clearEarlier();
        followBottom=true;
        latest.setVisibility(View.GONE);
        ScrollView target=scroll;
        target.post(()->{if(scroll==target&&followBottom)target.scrollTo(0,body.getHeight());});
    }
    boolean atBottom(){
        return body.getHeight()-scroll.getScrollY()-scroll.getHeight()<dp(60);
    }
    final ArrayList<String> trail=new ArrayList<>();
    GridLayout tools;

    final Map<String,Map<String,Photo>> serverPhotos=new HashMap<>();
    final Map<String,Map<String,String>> serverDrafts=new HashMap<>();
    Map<String,Photo> photos=new HashMap<>();
    LinearLayout attachment;
    boolean picking;


    void pickPhoto(){
        if(sending||listening||picking)return;
        if(!pending.isEmpty()){toast("请先处理待确认的问题");return;}
        Intent picker=new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES).setType("image/*");
        try{startActivityForResult(picker,42);}
        catch(ActivityNotFoundException e){startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*"),42);}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=42||result!=RESULT_OK||data==null||data.getData()==null)return;
        String target=id;
        picking=true;showPhoto();
        submitter.execute(()->{
            try{
                Photo photo=new Photo(this,data.getData());
                runOnUiThread(()->photos.put(target,photo));
            }catch(Exception e){runOnUiThread(()->toast("图片读取失败，请重新选择"));}
            finally{runOnUiThread(()->{picking=false;if(!isDestroyed())showPhoto();});}
        });
    }
    void showPhoto(){
        if(attachment==null||id.isEmpty())return;
        attachment.removeAllViews();
        Photo photo=photos.get(id);
        attachment.setVisibility(picking||photo!=null?View.VISIBLE:View.GONE);
        if(picking){attachment.addView(text("正在处理图片…",14,MUTED,false));return;}
        if(photo==null)return;
        ImageView view=new ImageView(this);view.setImageBitmap(photo.preview);
        view.setContentDescription("已选图片");attachment.addView(view,dp(64),dp(64));
        flex(attachment,text("已附图 · 发送后交给 AI 识别",13,MUTED,false));
        attachment.addView(button("移除",ACCENT,MINT,()->{photos.remove(id);showPhoto();}));
    }
    LinearLayout page, body;
    ScrollView scroll;
    EditText input;
    TextView status;
    TextView send;
    ImageView expand;
    String id="", filter="全部", search="", lastStatus="", pending="", lastChat="";
    Map<String,String> drafts=new HashMap<>();
    final ExecutorService net=Executors.newFixedThreadPool(2);
    LocalSpeech mic;
    Api.Stream stream;
    TextView live;
    final Map<String,String> unconfirmed=new HashMap<>();
    String speechDraft="", inFlight="", outgoing="", failed="", failure="";
    volatile int revision;
    int loadingVersion=-1;
    String stage="";
    final ExecutorService submitter=Executors.newSingleThreadExecutor();
    SharedPreferences prefs;
    boolean sending, listening;
    String expected="",initial="";
    int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    GradientDrawable bg(int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    LinearLayout box(boolean vertical){
        LinearLayout b=new LinearLayout(this);b.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER_VERTICAL);return b;
    }
    TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(5),dp(4),dp(5),dp(4));return t;
    }
    TextView button(String s,int color,int fill,Runnable click){
        TextView t=text(s,15,color,true);t.setGravity(Gravity.CENTER);t.setMinHeight(dp(48));
        t.setPadding(dp(12),dp(6),dp(12),dp(6));t.setBackground(bg(fill,7));
        t.setForeground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf((color&0xffffff)|0x26000000),null,bg(BG,7)));
        t.setOnClickListener(v->click.run());return t;
    }
    void flex(LinearLayout b,View v){b.addView(v,new LinearLayout.LayoutParams(-1,-2,1));}
    void block(LinearLayout b,View v){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(5),0,dp(5));b.addView(v,lp);
    }
    EditText field(String hint){
        EditText e=new EditText(this);e.setHint(hint);e.setHintTextColor(MUTED);e.setTextColor(INK);e.setTextSize(16);
        e.setBackground(bg(SURFACE,8));e.setMinHeight(dp(48));e.setPadding(dp(14),dp(10),dp(14),dp(10));return e;
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    public void onCreate(Bundle state){
        super.onCreate(state);loadPalette();prefs=getSharedPreferences("hub",0);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        markdown=renderer();
        page=box(true);page.setClipToPadding(false);page.setGravity(Gravity.TOP);page.setBackgroundColor(BG);
        page.setOnApplyWindowInsetsListener((v,i)->{
            Insets a=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime()|WindowInsets.Type.displayCutout());
            if(navigation!=null)navigation.setVisibility(i.isVisible(WindowInsets.Type.ime())||batch!=null&&!batch.selected.isEmpty()?View.GONE:View.VISIBLE);
            v.setPadding(dp(16)+a.left,a.top+dp(6),dp(16)+a.right,a.bottom+dp(6));return i;
        });
        setContentView(page);
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT,()->{
            back();
        });
        startForegroundService(new Intent(this,Watch.class));
        if(checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},1);
        String target=getIntent().getStringExtra("target");
        if(state==null&&target!=null)initial=target;
        if(state!=null&&state.containsKey("trail"))trail.addAll(state.getStringArrayList("trail"));
        if(state!=null){
            filter=state.getString("filter","全部");search=state.getString("search","");
            String draft=state.getString("draft","");
            if(!draft.isEmpty())drafts.put(state.getString("id","hub"),draft);
        }
        open(state==null?"hub":state.getString("id","hub"));
    }
    protected void onNewIntent(Intent i){
        super.onNewIntent(i);String target=i.getStringExtra("target");
        if(target!=null){initial=target;update();}
    }
    protected void onSaveInstanceState(Bundle b){b.putString("id",id);b.putString("filter",filter);b.putString("search",search);if(input!=null)b.putString("draft",input.getText().toString());b.putStringArrayList("trail",trail);super.onSaveInstanceState(b);}
    protected void onResume(){super.onResume();Watch.screen=new java.lang.ref.WeakReference<>(this);subscribe();update();}
    protected void onPause(){Watch.screen.clear();cancelVoice();closeStream();super.onPause();}
    protected void onDestroy(){if(batchDialog!=null)batchDialog.dismiss();page.removeCallbacks(expireStatus);if(mic!=null)mic.close();net.shutdownNow();submitter.shutdown();super.onDestroy();}
    ImageView glyph(int res,int color,int size){
        ImageView v=new ImageView(this);v.setImageResource(res);if(color!=0)v.setColorFilter(color);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));return v;
    }
    ImageView icon(int res,String title,int color,Runnable handler){
        ImageView v=glyph(res,color,48);v.setPadding(dp(13),dp(13),dp(13),dp(13));
        v.setContentDescription(title);v.setOnClickListener(x->handler.run());
        v.setBackgroundResource(android.R.drawable.list_selector_background);return v;
    }
    void divider(LinearLayout b){
        View line=new View(this);line.setBackgroundColor(LINE);b.addView(line,-1,dp(1));
    }
    void home(String tab){
        filter=tab;search="";enter("");
    }
    void back(){
        if(batch!=null&&!batch.selected.isEmpty()){batch.clear();return;}

        if(center!=null&&center.history){center.pending.performClick();return;}
        if(id.isEmpty()&&query!=null&&query.getVisibility()==View.VISIBLE){toggleSearch();return;}
        if(tools!=null&&tools.getVisibility()==View.VISIBLE){tools.setVisibility(View.GONE);return;}
        if(!trail.isEmpty())open(trail.remove(trail.size()-1));
        else if(id.equals("hub"))moveTaskToBack(true);
        else open(id.isEmpty()?"hub":"");
    }
    void enter(String target){
        if(!target.equals(id))trail.add(id);
        open(target);
    }
    void tool(int res,String label,Runnable action){
        LinearLayout tile=box(true);tile.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView image=glyph(res,ACCENT,56);
        image.setPadding(dp(15),dp(15),dp(15),dp(15));image.setBackground(bg(BG,13));
        TextView caption=text(label,13,MUTED,false);
        caption.setGravity(Gravity.CENTER);caption.setPadding(0,dp(7),0,dp(16));
        tile.addView(image);tile.addView(caption,-1,-2);
        tile.setOnClickListener(v->{tools.setVisibility(View.GONE);action.run();});
        GridLayout.LayoutParams lp=new GridLayout.LayoutParams();
        lp.width=0;lp.columnSpec=GridLayout.spec(GridLayout.UNDEFINED,GridLayout.FILL);
        tools.addView(tile,lp);
    }
    void sizeSend(TextView button){
        button.setMaxLines(1);
        button.setPadding(dp(4),0,dp(4),0);
        button.setMinWidth(dp(56));
        button.setAutoSizeTextTypeUniformWithConfiguration(12,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        button.setBackground(bg(ACCENT,4));
    }
    void expandInput(){
        if(listening||sending){toast("请等待当前输入完成");return;}
        tools.setVisibility(View.GONE);
        EditText original=input;
        String request=pending;
        Dialog dialog=new Dialog(this,android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout panel=box(true);
        panel.setOnApplyWindowInsetsListener((v,i)->{
            Insets a=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime()|WindowInsets.Type.displayCutout());
            v.setPadding(a.left+dp(16),a.top+dp(10),a.right+dp(16),a.bottom+dp(12));return i;
        });
        LinearLayout actions=box(false);
        actions.addView(button("收起",MUTED,SURFACE,dialog::dismiss));
        TextView title=text("编辑消息",17,INK,true);title.setGravity(Gravity.CENTER);flex(actions,title);
        EditText draft=field("输入消息…");draft.setGravity(Gravity.START|Gravity.TOP);
        draft.setText(original.getText());draft.setSelection(Math.max(0,original.getSelectionStart()),Math.max(0,original.getSelectionEnd()));
        Runnable restore=()->{
            if(input!=original)return;
            original.setText(draft.getText());
            original.setSelection(Math.max(0,draft.getSelectionStart()),Math.max(0,draft.getSelectionEnd()));
        };
        TextView submit=button("发送",ON_ACCENT,ACCENT,()->{
            if(input!=original||!request.equals(pending)){toast("会话或问题已变化，未发送");return;}
            if(draft.getText().toString().trim().isEmpty()&&!photos.containsKey(id)){toast("请输入消息");return;}
            dialog.setOnDismissListener(null);restore.run();dialog.dismiss();submit();
        });
        sizeSend(submit);actions.addView(submit,dp(56),dp(48));
        block(panel,actions);panel.addView(draft,new LinearLayout.LayoutParams(-1,0,1));
        dialog.setContentView(panel);dialog.setOnDismissListener(d->restore.run());
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        draft.requestFocus();dialog.show();
    }
    void toggleTools(){
        if(tools.getVisibility()==View.VISIBLE){tools.setVisibility(View.GONE);return;}
        getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(),0);
        tools.setVisibility(View.VISIBLE);
    }
    String codexMode="danger-full-access";
    String permissionKey(){return "codexMode/"+Servers.alias(this,"newCodex");}
    void codexPermissions(){
        String[] modes={"read-only","workspace-write","danger-full-access"};
        String[] names={"只读 · 按需审批","工作区可写 · 按需审批","完全访问 · 无需审批"};
        String[] notes={"只读。超出沙箱的操作需申请权限。","工作区为宿主主目录，可直接修改其中的文件。","关闭沙箱和命令审批。可直接读写宿主账号能访问的文件、执行命令及访问网络。"};
        block(body,text("会话权限",20,INK,true));
        RadioGroup choices=new RadioGroup(this);
        choices.setBackground(bg(SURFACE,8));choices.setPadding(dp(10),dp(4),dp(10),dp(4));
        TextView note=text("",14,MUTED,false);
        int saved=Math.max(0,Arrays.asList(modes).indexOf(prefs.getString(permissionKey(),Servers.builtIn(Servers.active(this))?modes[2]:modes[0])));
        for(int i=0;i<modes.length;i++){
            RadioButton item=new RadioButton(this);item.setId(View.generateViewId());
            item.setText(names[i]);item.setTextSize(16);item.setTextColor(i==2?RED:INK);
            item.setPadding(dp(6),0,0,0);item.setMinHeight(dp(50));
            item.setButtonTintList(android.content.res.ColorStateList.valueOf(i==2?RED:ACCENT));
            choices.addView(item,-1,-2);
        }
        choices.setOnCheckedChangeListener((group,checked)->{
            int index=group.indexOfChild(group.findViewById(checked));
            if(index<0)return;
            codexMode=modes[index];
            note.setText(notes[index]);note.setTextColor(index==2?RED:MUTED);
        });
        choices.check(choices.getChildAt(saved).getId());
        block(body,choices);block(body,note);
        block(body,text("首条消息发送成功后，下次新建会话会沿用此选择。",13,MUTED,false));
    }
    void create(){
        new AlertDialog.Builder(this).setTitle("新建会话").setItems(new String[]{"Codex","Pi","线上排查","测试环境排查"},
            (d,n)->enter(new String[]{"newCodex","newPi","query","newTestQuery"}[n])).show();
    }
    AlertDialog batchDialog;
    BatchActions batch;
    TextView sessionTitle;
    String displayName(JSONObject row){
        return shortNumber(row)+" · "+rowTitle(row);
    }
    String shortNumber(JSONObject row){
        return String.format(Locale.ROOT,"%02d",Watch.number(this,row.optString("id")));
    }
    String rowTitle(JSONObject row){
        String alias=Watch.label(this,row),title=row.optString("title");
        return alias.equals(title)?title:alias+" · "+title;
    }
    LinearLayout navigation;
    TextView decisionCount;
    DecisionCenter center;
    final LinkedHashMap<String,String> handled=new LinkedHashMap<>();
    void addNavigation(int current){
        navigation=box(false);
        navigation.setPadding(0,dp(5),0,0);
        String[] labels={"会话","调度","待决策"};
        int[] icons={R.drawable.ic_inbox,R.drawable.ic_route,R.drawable.ic_decision};
        for(int i=0;i<labels.length;i++){
            int tab=i,color=i==current?ACCENT:MUTED;
            FrameLayout cell=new FrameLayout(this);
            TextView item=text(labels[i],12,color,i==current);
            item.setGravity(Gravity.CENTER);
            item.setCompoundDrawablesRelativeWithIntrinsicBounds(0,icons[i],0,0);
            item.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(color));
            item.setCompoundDrawablePadding(dp(2));item.setMinHeight(dp(52));
            cell.addView(item,-1,-2);cell.setSelected(i==current);
            if(i==2){
                decisionCount=text("",11,BG,true);decisionCount.setGravity(Gravity.CENTER);
                decisionCount.setPadding(dp(4),0,dp(4),0);decisionCount.setMinWidth(dp(18));
                decisionCount.setBackground(bg(AMBER,12));decisionCount.setVisibility(View.GONE);
                FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
                decisionCount.setTranslationX(dp(19));cell.addView(decisionCount,lp);
            }
            cell.setBackgroundResource(android.R.drawable.list_selector_background);
            cell.setOnClickListener(v->{
                if(tab==current)return;
                trail.clear();
                if(tab==1)open("hub");
                else home(tab==2?"待决策":"全部");
            });
            navigation.addView(cell,new LinearLayout.LayoutParams(0,-2,1));
        }
        View border=new View(this);border.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));lp.setMargins(-dp(16),0,-dp(16),0);
        page.addView(border,lp);page.addView(navigation,-1,-2);
    }
    void activeSessions(){
        JSONArray rows=Watch.rows;
        ArrayList<String> targets=new ArrayList<>(),labels=new ArrayList<>();
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);
            if(!"run".equals(row.optString("state"))&&!DecisionCenter.waiting(this,row))continue;
            targets.add(row.optString("id"));labels.add(displayName(row)+" · "+state(row));
        }
        if(targets.isEmpty()){toast("暂无活跃会话");return;}
        new AlertDialog.Builder(this).setTitle("活跃会话")
            .setItems(labels.toArray(new String[0]),(d,i)->enter(targets.get(i))).setNegativeButton("关闭",null).show();
    }
    void chatMenu(){
        new AlertDialog.Builder(this).setItems(new String[]{"重命名与语音别名","全局调度","手机助手设置"},(d,i)->{
            if(i==0)new Workflows(this).rename();
            else if(i==1)enter("hub");else voiceSettings();
        }).show();
    }
    void open(String next){
        earlier=null;jumpTarget=null;batch=null;sessionTitle=null;navigation=null;decisionCount=null;center=null;query=null;
        cancelVoice();closeStream();revision++;page.removeCallbacks(expireStatus);task=null;
        if(input!=null)drafts.put(id,input.getText().toString());
        id=next;tools=null;input=null;lastRows=null;lastChat="";pending="";page.removeAllViews();
        boolean hub=id.equals("hub");
        LinearLayout head=box(false);
        boolean decisions=id.isEmpty()&&filter.equals("待决策");
        status=text("",12,MUTED,false);status.setSingleLine();status.setEllipsize(TextUtils.TruncateAt.END);
        status.setOnClickListener(v->new Servers(this).show());
        if(id.isEmpty()||hub){
            String label=hub?"调度":decisions?"待决策":filter.equals("全部")?"会话":filter;
            LinearLayout names=box(true);
            TextView title=text(label,21,INK,true);title.setPadding(dp(10),0,0,0);
            names.addView(title);
            if(hub){
                status.setPadding(dp(10),0,0,0);names.addView(status);
                status.setOnClickListener(null);status.setClickable(false);
                names.setContentDescription("调度 · 查看活跃会话");
                names.setMinimumHeight(dp(48));names.setGravity(Gravity.CENTER_VERTICAL);
                names.setOnClickListener(v->activeSessions());
            }
            head.addView(names,new LinearLayout.LayoutParams(0,-2,1));
            if(hub)head.addView(icon(R.drawable.ic_history,"我的输入",INK,()->new InputHistory(this)));
            if(!decisions&&!hub){
                head.addView(icon(R.drawable.ic_query,"搜索会话",INK,this::toggleSearch));
                head.addView(icon(R.drawable.ic_filter,"筛选会话",filter.equals("全部")?INK:ACCENT,this::chooseFilter));
            }
            if(!decisions)head.addView(icon(R.drawable.ic_plus,"新建会话",INK,this::create));
            head.addView(icon(R.drawable.ic_dots,"手机助手设置",INK,this::voiceSettings));
        }else{
            head.addView(icon(R.drawable.ic_back,"返回",INK,this::back));
            JSONObject t=Watch.find(id);
            boolean session=!id.startsWith("new")&&!id.equals("query");
            TextView title=text(t!=null?displayName(t):id.equals("query")?"线上排查":id.equals("newTestQuery")?"测试环境排查":id.equals("newPi")?"新建 Pi":session?"会话":"新建 Codex",17,INK,true);
            title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout names=box(true);title.setPadding(0,0,0,0);names.addView(title);
            status.setPadding(0,0,0,0);names.addView(status);
            head.addView(names,new LinearLayout.LayoutParams(0,-2,1));
            if(session){
                sessionTitle=title;
                head.addView(icon(R.drawable.ic_history,"我的输入",INK,()->new InputHistory(this)));
                head.addView(icon(R.drawable.ic_dots,"更多操作",INK,this::chatMenu));
            }else head.addView(icon(R.drawable.ic_hub,"全局调度",ACCENT,()->enter("hub")));
        }
        LinearLayout.LayoutParams header=new LinearLayout.LayoutParams(-1,-2);
        header.setMargins(-dp(10),0,-dp(10),dp(4));
        page.addView(head,header);
        View hairline=new View(this);hairline.setBackgroundColor(LINE);
        LinearLayout.LayoutParams rule=new LinearLayout.LayoutParams(-1,dp(1));
        rule.setMargins(-dp(16),0,-dp(16),0);page.addView(hairline,rule);
        if(id.isEmpty()){status.setGravity(Gravity.CENTER);page.addView(status,-1,-2);}
        if(!id.isEmpty())addProgress();else activity=null;
        if(id.isEmpty()){
            if(decisions){
                center=new DecisionCenter(this);
                addNavigation(2);update();return;
            }
            if(filter.equals("已归档"))loadArchive("");
            query=field("搜索编号、项目、会话或别名");query.setSingleLine();query.setText(search);
            query.setMinHeight(dp(36));query.setTextSize(14);query.setPadding(dp(10),dp(5),dp(10),dp(5));
            query.setVisibility(search.isEmpty()?View.GONE:View.VISIBLE);
            query.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_query,0,0,0);
            query.setCompoundDrawablePadding(dp(9));query.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(MUTED));
            query.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence s,int a,int b,int c){}
                public void onTextChanged(CharSequence s,int a,int b,int c){}
                public void afterTextChanged(Editable s){search=s.toString();list();sessions.setSelection(0);}
            });
            block(page,query);
            if(sessions==null){
                sessions=new ListView(this);
                sessions.setDivider(new android.graphics.drawable.ColorDrawable(LINE));
                sessions.setDividerHeight(dp(1));sessions.setAdapter(adapter);
            }
            LinearLayout.LayoutParams area=new LinearLayout.LayoutParams(-1,0,1);
            area.setMargins(-dp(16),0,-dp(16),0);
            batch=new BatchActions(this);
            page.addView(sessions,area);page.addView(batch,-1,-2);
            addNavigation(0);update();return;
        }
        query=null;
        followBottom=true;
        scroll=new ScrollView(this){
            float startY;
            @Override public boolean dispatchTouchEvent(MotionEvent event){
                if(event.getActionMasked()==MotionEvent.ACTION_DOWN)startY=event.getY();
                if(event.getActionMasked()==MotionEvent.ACTION_MOVE&&event.getY()-startY>dp(8)&&canScrollVertically(-1))
                    followBottom=false;
                boolean handled=super.dispatchTouchEvent(event);
                if(event.getActionMasked()==MotionEvent.ACTION_UP&&atBottom()&&!id.isEmpty())bottom();
                return handled;
            }
            @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
                super.onLayout(changed,l,t,r,b);
                if(scroll!=this)return;
                if(jumpTarget!=null){
                    View anchor=jumpTarget;jumpTarget=null;
                    if(anchor.getParent()==body||earlier!=null&&anchor.getParent()==earlier)
                        scrollTo(0,Math.max(0,anchor.getTop()+(anchor.getParent()==earlier?earlier.getTop():0)-dp(8)));
                }else if(followBottom)scrollTo(0,body.getHeight());
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        body=box(true);body.setGravity(Gravity.TOP);scroll.addView(body);
        page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        latest=button("↓  最新消息",ACCENT,MINT,this::bottom);
        latest.setVisibility(View.GONE);
        page.addView(latest,new LinearLayout.LayoutParams(-1,-2));
        scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{
            if(v!=scroll||id.isEmpty())return;
            if(!followBottom&&y>oy&&atBottom())followBottom=true;
            latest.setVisibility(followBottom?View.GONE:View.VISIBLE);
        });
        quick=box(true);block(page,quick);quick.setVisibility(View.GONE);
        if(!id.isEmpty()){
            attachment=box(false);block(page,attachment);showPhoto();
            LinearLayout bar=box(false);bar.setBaselineAligned(false);bar.setGravity(Gravity.BOTTOM);
            LinearLayout editor=new LinearLayout(this){
                @Override protected void onMeasure(int width,int height){
                    super.onMeasure(width,height);
                    EditText field=(EditText)getChildAt(1);
                    View corner=getChildAt(2);
                    int visibility=field.getLineCount()>1?VISIBLE:GONE;
                    if(corner.getVisibility()!=visibility){
                        corner.setVisibility(visibility);
                        super.onMeasure(width,height);
                    }
                }
            };
            editor.setGravity(Gravity.CENTER_VERTICAL);editor.setBackground(bg(SURFACE,8));editor.setBaselineAligned(false);
            editor.addView(icon(R.drawable.ic_mic,"语音输入",INK,this::listen));
            input=field(hub?"说说你想做什么…":"输入消息…");input.setBackground(null);
            input.setPadding(0,dp(7),dp(5),dp(7));input.setMaxLines(3);input.setText(drafts.get(id));
            editor.addView(input,new LinearLayout.LayoutParams(0,-2,1));
            expand=icon(R.drawable.ic_expand,"展开输入框",ACCENT,this::expandInput);
            expand.setPadding(dp(8),dp(8),dp(8),dp(8));expand.setVisibility(View.GONE);
            LinearLayout.LayoutParams corner=new LinearLayout.LayoutParams(dp(36),dp(36));corner.gravity=Gravity.BOTTOM;
            editor.addView(expand,corner);
            bar.addView(editor,new LinearLayout.LayoutParams(0,-2,1));
            bar.addView(icon(R.drawable.ic_add_tool,"工具栏",INK,this::toggleTools));
            send=button("发送",ON_ACCENT,ACCENT,this::submit);
            sizeSend(send);send.setContentDescription("发送");send.setEnabled(!sending);
            bar.addView(send,new LinearLayout.LayoutParams(dp(56),dp(48)));block(page,bar);
            tools=new GridLayout(this);tools.setColumnCount(4);tools.setBackgroundColor(SURFACE);
            tools.setPadding(dp(14),dp(24),dp(14),dp(10));tools.setVisibility(View.GONE);
            tools.setMinimumHeight(Math.min(dp(152),getResources().getDisplayMetrics().heightPixels/4));
            for(int col=0;col<4;col++){
                GridLayout.LayoutParams cell=new GridLayout.LayoutParams(GridLayout.spec(0),GridLayout.spec(col,1f));
                cell.width=0;cell.height=0;tools.addView(new Space(this),cell);
            }
            tool(R.drawable.ic_tasks,"工作流",()->new Workflows(this).show());
            tool(R.drawable.ic_image,"图片",this::pickPhoto);
            tool(R.drawable.ic_mic,"语音",this::listen);
            if(sessionTitle!=null)tool(R.drawable.ic_label,"会话命名",()->new Workflows(this).rename());
            else tool(R.drawable.ic_query,"线上排查",()->enter("query"));
            LinearLayout.LayoutParams tray=new LinearLayout.LayoutParams(-1,-2);
            tray.setMargins(-dp(16),dp(4),-dp(16),0);
            page.addView(tools,tray);
            input.setOnClickListener(v->tools.setVisibility(View.GONE));
            boolean test=id.equals("newTestQuery");
            if(id.equals("query")||test){
                block(body,text(test?"测试环境 · 只读排查":"只读排查",25,INK,true));
                block(body,text(test?"填写测试环境、服务和现象。只查指定测试目标，环境不明确时先询问。":"填写服务、时间和现象，交给独立的 Codex 会话排查。",16,MUTED,false));
                for(String s:new String[]{"接口报错","日志检索","延迟升高","发布回溯"})
                    shortcut(R.drawable.ic_query,s,()->input.setText(getString(test?R.string.test_query_template:R.string.query_template,s)));
            }else if(id.equals("newCodex"))codexPermissions();
            else if(id.equals("newPi"))block(body,text("从本机主目录开始新会话。Pi 使用宿主现有工具权限。",16,MUTED,false));
        }
        if(hub){addNavigation(1);page.requestApplyInsets();}
        subscribe();
        update();
    }
    void cancelVoice(){
        if(listening){
            mic.cancel();listening=false;
            if(input!=null)input.setText(speechDraft);
        }
        expected="";
    }
    void closeStream(){
        if(stream!=null)stream.close();
        stream=null;
        if(live!=null)body.removeView(live);
        live=null;
    }
    void subscribe(){
        if(Watch.screen.get()!=this||id.isEmpty()||id.equals("query")||id.startsWith("new"))return;
        Api.Stream subscription=new Api.Stream();
        stream=subscription;
        subscription.listen(getApplicationContext(),id,event->runOnUiThread(()->{
            if(stream!=subscription||isDestroyed())return;
            if(event.optBoolean("decision")&&Watch.instance!=null){
                Watch.instance.refresh();return;
            }
            if(event.optBoolean("done")||event.optBoolean("disconnected")){
                if(event.optBoolean("disconnected"))status.setText("连接中断，正在同步历史…");
                update();
            }else if(event.has("status")&&!listening){
                stage=event.optString("status");displayStage(stage);
            }else if(event.has("text")){
                boolean bottom=followBottom;
                displayStage("正在生成回复");
                if(live==null||live.getParent()!=body){
                    live=text("",16,INK,false);messageActions(live,null,false);
                    live.setLineSpacing(dp(4),1);block(body,live);
                }
                live.setText(event.optString("text"));
                if(bottom)bottom();else latest.setVisibility(View.VISIBLE);
            }
        }));
    }
    void shortcut(int icon,String label,Runnable click){
        LinearLayout line=box(false);line.setMinimumHeight(dp(58));line.setPadding(dp(6),0,dp(6),0);
        line.addView(glyph(icon,ACCENT,21));
        TextView title=text(label,16,INK,false);title.setPadding(dp(14),0,0,0);flex(line,title);
        line.addView(glyph(R.drawable.ic_next,MUTED,17));line.setOnClickListener(v->click.run());
        line.setBackgroundResource(android.R.drawable.list_selector_background);
        body.addView(line,-1,-2);divider(body);
    }
    void welcome(){
        LinearLayout intro=box(true);intro.setPadding(dp(6),dp(42),0,dp(30));
        intro.addView(glyph(R.drawable.mark,0,54));
        TextView title=text("今天想处理什么？",27,INK,true);
        title.setPadding(0,dp(16),0,dp(8));intro.addView(title);
        TextView desc=text("描述任务，我会找到相关会话并跟进回复。",15,MUTED,false);
        desc.setPadding(0,0,0,0);desc.setLineSpacing(dp(4),1);intro.addView(desc);body.addView(intro,-1,-2);
        shortcut(R.drawable.ic_state,"汇总各项目进度",()->{input.setText("汇总当前执行中和等待决策的项目，列出各自进度。");submit();});
        shortcut(R.drawable.ic_tasks,"查看需要我决定的事",()->home("待决策"));
        shortcut(R.drawable.ic_query,"排查线上问题",()->enter("query"));
    }
    String state(JSONObject t){
        switch(t.optString("state")){case "wait":return "待决策";case "run":return "执行中";default:return "空闲";}
    }
    JSONArray archivedRows=new JSONArray();
    String archiveCursor="";
    boolean fetchingArchive;
    void loadArchive(String cursor){
        if(fetchingArchive)return;
        String source=Servers.active(this);
        fetchingArchive=true;
        if(cursor.isEmpty()){archivedRows=new JSONArray();archiveCursor="";}
        net.execute(()->{
            try{
                JSONObject result=Api.call(this,"op","archived","key",cursor);
                JSONArray items=result.getJSONArray("rows");
                runOnUiThread(()->{
                    if(!source.equals(Servers.active(this)))return;
                    for(int i=0;i<items.length();i++)archivedRows.put(items.optJSONObject(i));
                    archiveCursor=result.optString("cursor");
                });
            }catch(Exception e){runOnUiThread(()->toast(e.getMessage()));}
            finally{runOnUiThread(()->{
                fetchingArchive=false;
                if(!isDestroyed()&&id.isEmpty()&&filter.equals("已归档"))list();
            });}
        });
    }
    void confirmDelete(JSONObject row){
        String label=Watch.numbered(this,row);
        String warning="Pi".equals(row.optString("engine"))?"会话文件将移入宿主回收站。":"将从 Codex 删除此会话，无法通过取消归档恢复。";
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("删除会话？")
            .setMessage("「"+label+"」\n"+warning+"调度页已有记录不会同步删除。")
            .setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->changeSession(row,"delete")).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(RED);
    }
    boolean hasDraft(String target){
        return photos.containsKey(target)||!drafts.getOrDefault(target,"").isEmpty();
    }
    boolean archiving;
    void archive(JSONObject row,boolean restore){
        if(!restore&&"Pi".equals(row.optString("engine"))){confirmDelete(row);return;}
        changeSession(row,restore?"unarchive":"archive");
    }
    void forgetSession(String target){
        String alias=Servers.alias(this,target);
        prefs.edit().remove(alias).remove("selected/"+alias).remove("viewed/"+alias).apply();
        trail.removeIf(target::equals);unconfirmed.remove(target);
    }
    void changeSession(JSONObject row,String op){
        if(archiving)return;
        String target=row.optString("id");
        boolean delete=op.equals("delete"),restore=op.equals("unarchive");
        if(!restore&&hasDraft(target)){toast("还有未发送的草稿，请先处理");return;}
        archiving=true;
        submitter.execute(()->{
            try{
                Api.call(this,"op",op,"id",target,"decision",delete?"delete":"","key",row.optString("time"));
                if(Watch.instance!=null)Watch.instance.refresh();
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    if(delete)forgetSession(target);
                    toast(delete?"已删除会话":restore?"已取消归档":"已归档，可在「已归档」中恢复");
                    if(filter.equals("已归档"))loadArchive("");
                });
            }catch(Exception e){runOnUiThread(()->toast(e.getMessage()));}
            finally{runOnUiThread(()->archiving=false);}
        });
    }
    boolean pinned(JSONObject row){
        return prefs.getBoolean("selected/"+Servers.alias(this,row.optString("id")),false);
    }
    void togglePin(JSONObject row){
        String key="selected/"+Servers.alias(this,row.optString("id"));
        boolean value=!pinned(row);
        prefs.edit().putBoolean(key,value).apply();
        list();sessions.setSelection(0);toast(value?"会话已置顶":"已取消置顶");
    }
    JSONArray lastRows;
    ListView sessions;
    EditText query;
    void toggleSearch(){
        if(query.getVisibility()==View.VISIBLE){
            query.setText("");query.setVisibility(View.GONE);
            getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(query.getWindowToken(),0);
        }else{
            query.setVisibility(View.VISIBLE);query.requestFocus();
            query.post(()->{if(query!=null)getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(query,0);});
        }
    }
    void chooseFilter(){
        String[] options={"全部","执行中","Codex","Pi","已归档","置顶","Orca"};
        new AlertDialog.Builder(this).setTitle("筛选会话")
            .setSingleChoiceItems(options,Arrays.asList(options).indexOf(filter),(dialog,i)->{
                dialog.dismiss();filter=options[i];open("");sessions.setSelection(0);
            }).show();
    }
    static final long REVIEW_MS=15*60_000L;
    final Runnable expireStatus=this::list;
    String viewedKey(JSONObject row){
        return "viewed/"+Servers.alias(this,row.optString("id"));
    }
    String listStatus(JSONObject row,long now){
        String state=row.optString("state");
        if(state.equals("run")||state.equals("wait"))return state(row);
        long time=row.optLong("time");
        return state.equals("idle")&&time>now-REVIEW_MS&&time<=now&&time>prefs.getLong(viewedKey(row),0)?"已停止":"";
    }
    static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm",Locale.ROOT);
    static final DateTimeFormatter MONTH_DAY=DateTimeFormatter.ofPattern("MM-dd",Locale.ROOT);
    static String updateTime(long time,LocalDate today){
        if(time<=0)return "";
        java.time.ZonedDateTime updated=Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault());
        LocalDate date=updated.toLocalDate();
        if(date.equals(today))return updated.format(CLOCK);
        if(date.equals(today.minusDays(1)))return "昨天";
        return date.getYear()==today.getYear()?date.format(MONTH_DAY):date.toString();
    }
    void markViewed(JSONObject row){
        if(row!=null&&"idle".equals(row.optString("state"))){
            long time=row.optLong("time");
            if(time>prefs.getLong(viewedKey(row),0))prefs.edit().putLong(viewedKey(row),time).apply();
        }
    }
    final ArrayList<JSONObject> visibleRows=new ArrayList<>();
    View footer;
    final BaseAdapter adapter=new BaseAdapter(){
        public int getCount(){return visibleRows.size()+(footer==null?0:1);}
        public JSONObject getItem(int i){return i<visibleRows.size()?visibleRows.get(i):null;}
        public long getItemId(int i){return i;}
        public int getItemViewType(int i){return i<visibleRows.size()?0:IGNORE_ITEM_VIEW_TYPE;}
        public View getView(int i,View recycled,ViewGroup parent){
            JSONObject row=getItem(i);
            if(row==null)return footer;
            boolean archived=filter.equals("已归档");
            String name=rowTitle(row);
            boolean pin=!archived&&pinned(row);
            String badge=listStatus(row,System.currentTimeMillis());
            boolean selecting=!batch.selected.isEmpty();
            List<Object> key=Arrays.asList(row.toString(),name,pin,archived,badge,LocalDate.now(),selecting,batch.selected.contains(row.optString("id")));
            if(recycled!=null&&key.equals(recycled.getTag()))return recycled;
            View view=sessionRow(row,name,pin,archived,badge);view.setTag(key);return view;
        }
    };
    JSONArray sessionRows(){return filter.equals("Orca")?Watch.orcaRows:Watch.rows;}
    void list(){
        boolean archived=filter.equals("已归档");
        JSONArray rows=archived?archivedRows:sessionRows();
        visibleRows.clear();
        page.removeCallbacks(expireStatus);
        long now=System.currentTimeMillis();
        long expiry=LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        String term=search.toLowerCase(Locale.ROOT).trim();
        boolean byNumber=term.matches("[0-9]+号");
        Set<JSONObject> pins=new HashSet<>();
        for(int i=0;i<rows.length();i++){
            JSONObject t=rows.optJSONObject(i);
            boolean pin=!archived&&pinned(t);
            if(filter.equals("置顶")){if(!pin)continue;}
            else if(!archived&&!filter.equals("Orca")&&!filter.equals("全部")&&!filter.equals(state(t))&&!filter.equals(t.optString("engine")))continue;
            if(byNumber){
                if(!term.equals(Watch.number(this,t.optString("id"))+"号"))continue;
            }else if(!term.isEmpty()&&!(Watch.label(this,t)+" "+t.optString("project")+" "+t.optString("title")).toLowerCase(Locale.ROOT).contains(term)
                    &&!term.equals(String.valueOf(Watch.number(this,t.optString("id")))))continue;
            if(pin)pins.add(t);
            visibleRows.add(t);
            if("已停止".equals(listStatus(t,now)))expiry=Math.min(expiry,t.optLong("time")+REVIEW_MS);
        }
        page.postDelayed(expireStatus,expiry-now);
        visibleRows.sort((a,b)->{
            int priority=Boolean.compare(pins.contains(b),pins.contains(a));
            return priority!=0?priority:Long.compare(b.optLong("time"),a.optLong("time"));
        });
        footer=null;
        if(archived&&fetchingArchive)footer=text("正在读取归档…",14,MUTED,false);
        else if(archived&&!archiveCursor.isEmpty())footer=button("加载更多",ACCENT,MINT,()->loadArchive(archiveCursor));
        else if(visibleRows.isEmpty())footer=text(Watch.status.isEmpty()?filter.equals("置顶")?"在会话列表左滑，点「置顶」加入这里":"当前没有匹配的会话":Watch.status,14,MUTED,false);
        if(!batch.selected.isEmpty()){
            Set<String> visible=new HashSet<>();
            for(JSONObject row:visibleRows)visible.add(row.optString("id"));
            batch.selected.retainAll(visible);
            batch.update();
        }else adapter.notifyDataSetChanged();
    }
    View sessionRow(JSONObject t,String name,boolean pinned,boolean archived,String badge){
        String project=t.optString("project"),engine=t.optString("engine");
        LinearLayout line=box(false);line.setPadding(dp(16),dp(7),dp(16),dp(7));line.setMinimumHeight(dp(56));
        TextView number=text(shortNumber(t),14,pinned?ACCENT:MUTED,false);
        number.setTypeface(Typeface.MONOSPACE);number.setPadding(0,0,dp(12),0);
        number.setMinWidth(dp(34));line.addView(number);
        LinearLayout detail=box(true);
        TextView title=text(name,15,INK,true);
        title.setPadding(0,0,0,0);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);detail.addView(title);
        LinearLayout meta=box(false);
        TextView sub=text(engine+"  ·  "+project,12,MUTED,false);sub.setPadding(0,dp(1),dp(5),0);
        sub.setSingleLine();sub.setEllipsize(TextUtils.TruncateAt.END);meta.addView(sub,new LinearLayout.LayoutParams(-2,-2));
        if(pinned){ImageView pin=glyph(R.drawable.ic_pin,ACCENT,13);pin.setContentDescription("已置顶");meta.addView(pin);}
        detail.addView(meta);line.addView(detail,new LinearLayout.LayoutParams(0,-2,1));
        if(!badge.isEmpty()){
            int color=badge.equals("待决策")?AMBER:badge.equals("执行中")?ACCENT:MUTED;
            TextView label=text(badge,12,color,true);label.setPadding(dp(6),0,0,0);
            int res=badge.equals("待决策")?R.drawable.ic_wait:badge.equals("执行中")?R.drawable.ic_run:R.drawable.ic_stop;
            android.graphics.drawable.Drawable mark=getDrawable(res);mark.setBounds(0,0,dp(14),dp(14));mark.setTint(color);
            label.setCompoundDrawablesRelative(mark,null,null,null);label.setCompoundDrawablePadding(dp(4));line.addView(label);
        }else if(t.optLong("time")>0){
            TextView time=text(updateTime(t.optLong("time"),LocalDate.now()),12,MUTED,false);
            time.setPadding(dp(6),0,0,0);time.setSingleLine();line.addView(time);
        }
        line.setBackgroundResource(android.R.drawable.list_selector_background);
        if(pinned)line.setBackgroundColor(PIN);
        if(!batch.selected.isEmpty()){
            batch.bind(line,t.optString("id"));return line;
        }
        return new ArchiveDrawer(this,line,t,archived);
    }
    Markwon markdown;
    Markwon renderer(){
        return Markwon.builder(this).usePlugin(TablePlugin.create(this))
            .usePlugin(StrikethroughPlugin.create()).usePlugin(TaskListPlugin.create(this))
            .usePlugin(new AbstractMarkwonPlugin(){
                @Override public void configureTheme(MarkwonTheme.Builder theme){
                    theme.linkColor(ACCENT).blockQuoteColor(ACCENT).codeBackgroundColor(MINT)
                        .codeBlockBackgroundColor(SURFACE).codeBlockMargin(dp(10)).blockMargin(dp(20))
                        .headingBreakHeight(0).headingTextSizeMultipliers(new float[]{1.42f,1.27f,1.15f,1.1f,1,1});
                }
                @Override public void configureConfiguration(MarkwonConfiguration.Builder config){
                    config.linkResolver((v,url)->{
                        android.net.Uri uri=android.net.Uri.parse(url);
                        if(!"https".equals(uri.getScheme())&&!"http".equals(uri.getScheme())){copy(url);return;}
                        try{startActivity(new Intent(Intent.ACTION_VIEW,uri));}catch(ActivityNotFoundException e){copy(url);}
                    });
                }
            }).build();
    }
    void copy(String value){
        ClipData clip=ClipData.newPlainText("Agent",value);
        PersistableBundle flags=new PersistableBundle();flags.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true);
        clip.getDescription().setExtras(flags);
        getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);
    }
    void messageActions(TextView view,String source,boolean photo){
        view.setOnLongClickListener(v->{
            String raw=source==null?view.getText().toString():source;
            if(raw.isBlank()){toast("没有可转发的文字");return true;}
            String[] items={"转发到钉钉","转发到微信","复制原文","选择文字"};
            new AlertDialog.Builder(this).setTitle(photo?"消息操作（仅文字）":"消息操作")
                .setItems(items,(dialog,index)->{
                    if(index==2){copy(raw);return;}
                    if(index==3){
                        TextView selection=text(raw,16,INK,false);
                        selection.setTextIsSelectable(true);
                        selection.setPadding(dp(20),dp(12),dp(20),dp(12));
                        ScrollView scroll=new ScrollView(this);scroll.addView(selection);
                        new AlertDialog.Builder(this).setTitle("选择文字").setView(scroll)
                            .setPositiveButton("完成",null).show();
                        return;
                    }
                    Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .setPackage(index==0?"com.alibaba.android.rimet":"com.tencent.mm")
                        .putExtra(Intent.EXTRA_TEXT,raw);
                    try{startActivity(share);}
                    catch(ActivityNotFoundException|SecurityException e){
                        toast("无法打开"+(index==0?"钉钉":"微信")+"，可长按复制原文");
                    }
                }).show();
            return true;
        });
    }
    LinearLayout messageGroup(JSONObject m,String engine){
        String who=m.optString("who"),raw=m.optString("text");
        boolean user=who.equals("我");
        LinearLayout group=box(true);group.setPadding(0,dp(4),0,dp(6));
        LinearLayout line=box(false);
        if(!user)line.addView(glyph(R.drawable.ic_agent,ACCENT,17));
        flex(line,text(user?(m.optBoolean("photo")?"我 · 图片":"我"):who.equals("Agent")?engine:who,13,user?MUTED:ACCENT,true));
        TextView content=text("",16,INK,false);content.setLineSpacing(dp(4),1);
        content.setTextIsSelectable(true);
        Spanned rendered;
        ArrayList<String> code=new ArrayList<>();
        try{
            Node doc=markdown.parse(raw);
            doc.accept(new AbstractVisitor(){
                @Override public void visit(FencedCodeBlock block){code.add(block.getLiteral());}
                @Override public void visit(IndentedCodeBlock block){code.add(block.getLiteral());}
            });
            rendered=markdown.render(doc);
        }catch(RuntimeException ex){rendered=new SpannedString(raw);}
        markdown.setParsedMarkdown(content,rendered);
        messageActions(content,raw,m.optBoolean("photo"));
        if(user){
            content.setBackground(bg(MINT,12));content.setPadding(dp(13),dp(9),dp(13),dp(9));
            content.setMaxWidth((int)(getResources().getDisplayMetrics().widthPixels*.82f));
            group.setGravity(Gravity.END);
        }
        ImageView copy=icon(R.drawable.ic_copy,"复制原文",MUTED,()->copy(raw));
        copy.setPadding(dp(15),dp(15),dp(15),dp(15));line.addView(copy);
        if(!code.isEmpty()){
            line.addView(icon(R.drawable.ic_code,"复制代码",ACCENT,()->{
                String[] blocks=code.toArray(new String[0]);
                for(int i=0;i<blocks.length;i++)blocks[i]=blocks[i].replaceFirst("\\n$","");
                if(blocks.length==1)copy(blocks[0]);
                else new AlertDialog.Builder(this).setTitle("选择要复制的代码").setItems(blocks,(d,n)->copy(blocks[n])).show();
            }));
        }
        if(user){
            if(code.isEmpty()&&!m.optBoolean("photo")){
                line.removeView(copy);
                LinearLayout bubble=box(false);
                bubble.addView(copy);
                bubble.addView(content,new LinearLayout.LayoutParams(-2,-2));
                group.addView(bubble,-2,-2);
            }else{
                group.addView(content,-2,-2);
                group.addView(line,-2,-2);
            }
        }else{
            group.addView(line,-1,-2);group.addView(content,-1,-2);
        }
        group.setTag(m);return group;
    }
    void message(JSONObject m,String engine){
        body.addView(messageGroup(m,engine),-1,-2);
        String who=m.optString("who");
        String target=m.optString("target");
        if(!target.isEmpty()&&who.equals("调度"))shortcut(R.drawable.ic_open,"打开委派会话",()->enter(target));
        JSONArray candidates=m.optJSONArray("options");
        if(candidates!=null)for(int j=0;j<candidates.length();j++){
            String dest=candidates.optString(j);JSONObject row=Watch.find(dest);if(row==null)continue;
            String name=row.optString("engine")+" · "+Watch.numbered(this,row);
            LinearLayout line=box(false);
            flex(line,button(name,INK,SURFACE,()->enter(dest)));
            String key=m.optString("key");
            if(!key.isEmpty()&&!"wait".equals(row.optString("state"))){
                String label="run".equals(row.optString("state"))?"追加指令":"确认委派";
                line.addView(button(label,ACCENT,MINT,()->post("dispatch",key,dest,"")));
            }
            body.addView(line,-1,-2);divider(body);
        }
    }
    void update(){
        if(isDestroyed())return;
        if(!initial.isEmpty()&&Watch.rows.length()>0){
            String next=initial;initial="";
            if(next.equals("hub")||Watch.find(next)!=null){enter(next);return;}
        }
        JSONObject t=Watch.find(id);
        if(t!=null&&sessionTitle!=null)sessionTitle.setText(displayName(t));
        String info=t==null?Servers.name(this,Servers.active(this))+"   ·   "+Watch.rows.length()+" 个会话":t.optString("engine")+" · "+t.optString("project")+(state(t).equals("空闲")?"":" · "+state(t));
        boolean hub="hub".equals(id);
        if(hub){
            int active=0;
            JSONArray rows=Watch.rows;
            for(int i=0;i<rows.length();i++){
                String state=rows.optJSONObject(i).optString("state");
                if(state.equals("run"))active++;
            }
            info=active+" 执行中  ·  "+DecisionCenter.count(this)+" 待决策";
        }

        statusInfo=id.equals(failed)&&!failure.isEmpty()?failure:Watch.status.isEmpty()?info:Watch.status;
        if(decisionCount!=null){
            int n=DecisionCenter.count(this);
            decisionCount.setText(n>99?"99+":Integer.toString(n));
            decisionCount.setVisibility(n==0?View.GONE:View.VISIBLE);
        }
        boolean posting=sending&&inFlight.equals(id);
        if(!posting&&!listening&&(id.isEmpty()||activity.getVisibility()!=View.VISIBLE||!Watch.status.isEmpty()))status.setText(statusInfo);
        if(id.isEmpty()){
            status.setVisibility(Watch.status.isEmpty()?View.GONE:View.VISIBLE);
            if(center!=null){center.refresh();return;}
            if(lastRows!=sessionRows()||!lastStatus.equals(Watch.status)){lastRows=sessionRows();lastStatus=Watch.status;list();}
        }else if(posting){
            if(activity.getVisibility()!=View.VISIBLE)displayStage(stage);
            if(body.getChildCount()==0&&!outgoing.isEmpty())pendingBubble(outgoing);
        }else if((hub||t!=null)&&loadingVersion!=revision){
            if(lastChat.isEmpty()&&body.getChildCount()==0)displayStage("正在加载对话");
            loadingVersion=revision;String target=id;int version=revision;
            net.execute(()->{
                try{
                    if(version!=revision)return;
                    JSONObject data=Api.call(this,"op","chat","id",target);
                    JSONArray messages=data.getJSONArray("chat");
                    runOnUiThread(()->{
                        if(!target.equals(id)||isDestroyed()||version!=revision)return;
                        showTask(data.optJSONObject("task"));
                        chat(t,messages);
                        markViewed(t);
                    });
                }catch(Exception e){runOnUiThread(()->{if(id.equals(target)&&version==revision){activity.setVisibility(View.GONE);status.setText(e.getMessage());}});}
                finally{runOnUiThread(()->{
                    if(loadingVersion!=version)return;
                    loadingVersion=-1;
                    JSONObject current=Watch.find(target);
                    if(version==revision&&current!=t&&current!=null&&current.has("request"))update();
                });}
            });
        }
    }
    void stepSummary(JSONArray steps){
        LinearLayout summary=box(true);
        TextView toggle=button("执行记录 · "+steps.length()+" 项",MUTED,SURFACE,()->{});
        toggle.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        toggle.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.ic_next,0);
        toggle.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(MUTED));
        TextView details=text("",14,MUTED,false);
        StringJoiner lines=new StringJoiner("\n");
        for(int i=0;i<steps.length();i++)lines.add(steps.optString(i));
        details.setText(lines.toString());details.setLineSpacing(dp(6),1);details.setVisibility(View.GONE);
        toggle.setOnClickListener(v->{
            boolean expand=details.getVisibility()==View.GONE;
            details.setVisibility(expand?View.VISIBLE:View.GONE);
            toggle.setText(expand?"收起执行记录":"执行记录 · "+steps.length()+" 项");
            if(expand){followBottom=false;latest.setVisibility(View.VISIBLE);}
        });
        summary.addView(toggle,-1,-2);summary.addView(details,-1,-2);block(body,summary);
    }
    void chat(JSONObject t,JSONArray messages){
        String sent=unconfirmed.get(id);
        if(sent!=null){
            for(int i=messages.length()-1;i>=0;i--){
                JSONObject row=messages.optJSONObject(i);
                if(!"我".equals(row.optString("who")))continue;
                if(row.optString("text").trim().equals(sent)||row.optString("text").endsWith("\n"+sent)){
                    unconfirmed.remove(id);sent=null;
                }
                break;
            }
        }
        String partial=live==null?"":live.getText().toString();
        JSONObject tail=messages.optJSONObject(messages.length()-1);

        boolean persisted=tail!=null&&!"我".equals(tail.optString("who"))&&tail.optString("text").trim().endsWith(partial.trim());
        if(live!=null&&(persisted||(task!=null&&!"run".equals(task.optString("state"))&&
                !"offline".equals(task.optString("state"))&&tail!=null&&!"我".equals(tail.optString("who"))))){
            body.removeView(live);live=null;
        }
        JSONArray steps=task==null?null:task.optJSONArray("steps");
        String signature=(steps==null?"":steps.toString())+messages.toString()+(t==null?"":t.toString())+Objects.toString(sent,"");
        String oldKey=pending;
        if(signature.equals(lastChat))return;
        boolean bottom=followBottom;
        lastChat=signature;body.removeAllViews();
        if(earlier!=null&&!bottom)body.addView(earlier,-1,-2);
        if(id.equals("hub")&&messages.length()==0&&sent==null&&live==null){welcome();return;}
        for(int i=0;i<messages.length();i++){
            if(steps!=null&&steps.length()>0&&i==messages.length()-1&&!"我".equals(tail.optString("who")))stepSummary(steps);
            message(messages.optJSONObject(i),t==null?"调度":t.optString("engine"));
        }
        if(steps!=null&&steps.length()>0&&(tail==null||"我".equals(tail.optString("who"))))stepSummary(steps);
        if(sent!=null)pendingBubble(sent);
        if(live!=null)block(body,live);
        if(id.equals("hub")){
            if(bottom)bottom();else latest.setVisibility(View.VISIBLE);
            return;
        }
        JSONObject q=t.optJSONObject("request");pending="";
        if(q!=null){
            if(!handled.containsKey(q.optString("key"))&&(tail==null||!"Agent".equals(tail.optString("who"))||!tail.optString("text").contains(q.optString("text")))){
                TextView question=text("需要决策\n"+q.optString("text"),16,AMBER,true);
                question.setBackground(bg(PEACH,8));block(body,question);
            }
            String key=q.optString("key");
            if(q.optString("kind").equals("answer")){if(!handled.containsKey(key))pending=key;}
            else if("desktop".equals(q.optString("kind")))block(body,text("涉及敏感信息、文件或多项问题，请在宿主确认。",15,AMBER,false));
        }else if(state(t).equals("待决策"))block(body,text("宿主正在等待确认，请在原客户端查看详情。",16,AMBER,false));
        if(!oldKey.isEmpty()&&!oldKey.equals(pending)&&input.length()>0&&!listening){
            String stale=input.getText().toString();input.setText("");
            new AlertDialog.Builder(this).setTitle("原问题已失效，回答未发送").setMessage(stale)
                .setNegativeButton("丢弃",null).setPositiveButton("恢复为草稿",(d,w)->{
                    if(id.equals(t.optString("id")))input.setText(stale);
                }).show();
        }
        send.setContentDescription(pending.isEmpty()?"发送":"回答");
        if(bottom)bottom();else latest.setVisibility(View.VISIBLE);
    }
    void submit(){
        if(listening){mic.finish();return;}
        String msg=input.getText().toString().trim();
        if(picking){toast("图片处理中，请稍候");return;}
        JSONObject row=Watch.find(id);
        JSONObject request=row==null?null:row.optJSONObject("request");
        if(request!=null&&"blocked".equals(request.optString("kind"))){
            showDecision(row);toast("草稿已保留，请先在原客户端处理审批或停止本轮");return;
        }
        if(photos.containsKey(id)){
            if(!pending.isEmpty()){toast("请先移除图片再回答确认问题");return;}
            if(msg.isEmpty())msg="请识别并说明这张图片。";
        }
        if(!msg.isEmpty())post(id.equals("hub")?"dispatch":pending.isEmpty()?"send":"resolve",pending,"",msg);
    }
    void displayStage(String label){
        activity.setVisibility(View.VISIBLE);
        activity.setContentDescription(label);
        if(!listening&&!label.contentEquals(status.getText()))status.setText(label);
    }
    void pendingBubble(String msg){
        if(id.equals("hub")&&lastChat.equals("[]"))body.removeAllViews();
        TextView mine=text(msg,16,INK,false);mine.setTextIsSelectable(true);messageActions(mine,msg,msg.startsWith("[图片] "));
        mine.setBackground(bg(MINT,12));mine.setPadding(dp(13),dp(9),dp(13),dp(9));
        mine.setMaxWidth((int)(getResources().getDisplayMetrics().widthPixels*.82f));
        LinearLayout.LayoutParams bubble=new LinearLayout.LayoutParams(-2,-2);bubble.gravity=Gravity.END;
        mine.setTag(msg);body.addView(mine,bubble);bottom();
    }
    void post(String op,String key,String choice,String msg){
        postTo(op,key,choice,msg,op.equals("dispatch")&&!key.isEmpty()?choice:id,false);
    }
    void postTo(String op,String key,String choice,String msg,String destination,boolean shortcut){
        if(sending||listening||!decisionBusy.isEmpty())return;
        quick.setVisibility(View.GONE);
        Photo photo=op.equals("send")||op.equals("workflow")||op.equals("dispatch")&&key.isEmpty()?photos.get(id):null;
        if(photo!=null){tools.setVisibility(View.GONE);attachment.setVisibility(View.GONE);}
        sending=true;String target=id;inFlight=id;outgoing=msg;failed="";failure="";
        revision++;send.setEnabled(false);send.setAlpha(0.45f);
        if(!msg.isEmpty()){
            pendingBubble(photo==null?msg:"[图片] "+msg);if(!shortcut){input.setText("");drafts.remove(id);}
        }
        boolean dispatch=op.equals("dispatch");
        stage=photo!=null?"正在上传图片":op.equals("workflow")?"正在启动工作流":dispatch?"正在连接调度服务":"正在提交";
        displayStage(stage);
        JSONObject labels=new JSONObject();
        if(dispatch){
            JSONArray rows=Watch.rows;
            for(int i=0;i<rows.length();i++){
                String name=rows.optJSONObject(i).optString("id");
                String aliasKey=Servers.alias(this,name);
                if(prefs.contains(aliasKey))try{labels.put(name,prefs.getString(aliasKey,""));}catch(JSONException ignored){}
            }
        }
        String permission=op.equals("send")&&destination.equals("newCodex")?codexMode:null;
        String modeKey=permissionKey();
        submitter.execute(()->{
            try{
                String next=Api.call(this,"op",op,"id",destination,"permission",permission,
                    "key",key,"decision",choice,"text",msg,"aliases",labels.toString(),"image",photo==null?"":photo.data).getString("id");
                if(permission!=null)prefs.edit().putString(modeKey,permission).apply();
                Watch watch=Watch.instance;
                if(watch!=null){
                    if(op.equals("resolve"))watch.resolved(destination,key);
                    if(dispatch&&!key.isEmpty())watch.resolved("hub",key);
                    watch.refresh();
                }
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    if(op.equals("resolve")||dispatch&&!key.isEmpty()){
                        JSONObject source=Watch.find(destination);
                        String title=source==null?"调度":displayName(source);
                        recordDecision(key,title,dispatch,destination,choice,msg);
                    }
                    if(photo!=null&&photos.remove(target,photo)&&target.equals(id))showPhoto();
                    if(!msg.isEmpty())unconfirmed.put(shortcut?target:next,msg);
                    if(id.equals(target)){
                        lastChat="";
                        if(!shortcut&&!target.equals(next)){
                            if(op.equals("workflow"))enter(next);else open(next);
                        }
                        status.setText("已提交，等待同步");
                    }
                });
            }catch(Exception e){runOnUiThread(()->{
                if(isDestroyed())return;
                if(photo!=null&&id.equals(target))showPhoto();
                failed=target;failure="提交未确认："+e.getMessage();
                if(id.equals(target))showTask(null);
                if(id.equals(target)){
                    if(!shortcut&&!msg.isEmpty())input.getText().insert(0,input.length()>0?msg+"\n":msg);
                    lastChat="";live=null;
                }else if(!shortcut&&!msg.isEmpty())drafts.merge(target,msg,(draft,original)->draft.isEmpty()?original:original+"\n"+draft);
                toast(failure);
            });}
            finally{runOnUiThread(()->{sending=false;inFlight="";outgoing="";if(send!=null){send.setEnabled(true);send.setAlpha(1f);}update();});}
        });
    }
    void alias(){
        EditText e=field("例如 A 或订单项目");String target=id,aliasKey=Servers.alias(this,id);e.setText(prefs.getString(aliasKey,""));
        new AlertDialog.Builder(this).setTitle("语音切换别名").setView(e).setNegativeButton("取消",null)
            .setPositiveButton("保存",(d,w)->{
                String name=e.getText().toString().trim();
                if(name.isEmpty())prefs.edit().remove(aliasKey).apply();else prefs.edit().putString(aliasKey,name).apply();
                open(target);
            }).show();
    }
    void switchServer(String url){
        String old=Servers.active(this);
        boolean same=old.equals(url)||Servers.builtIn(old)&&Servers.builtIn(url);
        closeStream();
        if(!same){
            if(input!=null)drafts.put(id,input.getText().toString());
            input=null;
            String from=Servers.builtIn(old)?Servers.LAN:old,to=Servers.builtIn(url)?Servers.LAN:url;
            serverDrafts.put(from,drafts);serverPhotos.put(from,photos);
            drafts=serverDrafts.computeIfAbsent(to,k->new HashMap<>());
            photos=serverPhotos.computeIfAbsent(to,k->new HashMap<>());
            handled.clear();sessions=null;visibleRows.clear();footer=null;unconfirmed.clear();trail.clear();search="";filter="全部";initial="";
        }
        Watch.select(this,url,same);
        failed="";failure="";archivedRows=new JSONArray();archiveCursor="";
        open(same?id:"hub");
    }
    void voiceSettings(){
        LinearLayout panel=box(true);panel.setPadding(dp(18),dp(10),dp(18),dp(10));
        Switch enabled=new Switch(this);enabled.setText("连接蓝牙耳机时播报任务提醒");
        enabled.setChecked(prefs.getBoolean("voice",true));enabled.setOnCheckedChangeListener((b,v)->prefs.edit().putBoolean("voice",v).apply());
        EditText command=field("例如：切换到 12 号、查看待决策");
        TextView servers=button("服务端 · "+Servers.name(this,Servers.active(this)),ACCENT,MINT,()->{});
        block(panel,servers);
        block(panel,command);
        block(panel,enabled);
        Switch ended=new Switch(this);ended.setText("执行中的任务结束时也提醒");
        ended.setChecked(prefs.getBoolean("notifyEnd",true));
        ended.setOnCheckedChangeListener((b,v)->prefs.edit().putBoolean("notifyEnd",v).apply());
        block(panel,ended);
        Switch auto=new Switch(this);auto.setText("前台朗读问题并听取回复");
        auto.setChecked(prefs.getBoolean("handsfree",false));
        auto.setOnCheckedChangeListener((b,v)->{
            prefs.edit().putBoolean("handsfree",v).apply();
            if(v&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},3);
        });
        block(panel,auto);
        block(panel,text("使用系统媒体输出，请确认耳机是当前播放设备。中文语音在手机离线识别。优先使用蓝牙耳机麦克风。\n可说「切换到 12 号」「切换到 A」「查看待决策」或「线上排查」。前台自动回复仅用于普通问题，说「回复内容，确认发送」。命令审批仍需点按。",15,MUTED,false));
        block(panel,button("测试播报",ACCENT,MINT,()->{
            if(Watch.instance==null||!Watch.instance.speak("管家已就绪，正在监听待决策消息。"))toast("中文语音引擎不可用");
        }));
        block(panel,button("后台设置",ACCENT,MINT,()->startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName())))));
        block(panel,button("停止监听并退出",AMBER,PEACH,()->{stopService(new Intent(this,Watch.class));finish();}));
        ScrollView options=new ScrollView(this);options.addView(panel);
        AlertDialog settings=new AlertDialog.Builder(this).setTitle("手机助手").setView(options).setNeutralButton("执行",(d,w)->route(command.getText().toString())).setPositiveButton("说话",(d,w)->listen()).setNegativeButton("关闭",null).show();
        servers.setOnClickListener(v->{settings.dismiss();new Servers(this).show();});
    }
    void offerReply(String key){
        if(listening||sending||!hasWindowFocus()||!prefs.getBoolean("handsfree",false)
                ||checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)return;
        if(input!=null&&input.length()>0)return;
        JSONArray rows=Watch.rows;
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i),q=row.optJSONObject("request");
            if(q!=null&&key.equals(q.optString("key"))&&"answer".equals(q.optString("kind"))){
                String next=row.optString("id");
                if(!drafts.getOrDefault(next,"").isEmpty())return;
                enter(next);pending=key;expected=key;listen();return;
            }
        }
    }
    void listen(){
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},2);return;
        }
        if(listening){mic.finish();return;}
        if(mic==null)mic=new LocalSpeech(this);
        String target=id,request=pending,automatic=expected;
        expected="";listening=true;status.setText("正在准备离线识别…");
        speechDraft=input==null?"":input.getText().toString();
        mic.start((source,partial)->{
            status.setText(getString(R.string.voice_progress,source,partial.isEmpty()?"请说话，再点一次结束":"正在识别…"));
            if(input!=null){input.setText(TextUtils.concat(speechDraft,partial));input.setSelection(input.length());}
        },words->{
            listening=false;
            if(input!=null)input.setText(speechDraft);
            if(Watch.screen.get()!=this||!target.equals(id)||!request.equals(pending)){
                toast("上下文已变化，请重新说话");return;
            }
            status.setText("已识别，请核对");
            if(!automatic.isEmpty()){
                String phrase=words.trim().replaceFirst("[。！.]+$","");
                String answer=phrase.replaceFirst("[，, ]*确认发送$","").trim();
                input.setText(answer);
                if(!answer.isEmpty()&&!phrase.matches(".*(不|不要|取消|别)确认发送$")&&phrase.endsWith("确认发送")&&automatic.equals(pending)
                    &&prefs.getBoolean("handsfree",false)&&Watch.instance!=null&&Watch.instance.headset())submit();
            }else route(words);
        },message->{listening=false;if(input!=null)input.setText(speechDraft);status.setText(message);toast(message);});
    }
    public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        if(code==3&&(results.length==0||results[0]!=0))prefs.edit().putBoolean("handsfree",false).apply();
        if(code==2&&results.length>0&&results[0]==0)listen();
    }
    static int spokenNumber(String name){
        if(!name.matches("[0-9零〇一二三四五六七八九十百千两]{1,8}号(会话)?"))return 0;
        String digits=name.substring(0,name.indexOf("号")).replace('两','二').replace('〇','零');
        int total=0,part=0;
        for(char c:digits.toCharArray()){
            int unit=c=='千'?1000:c=='百'?100:c=='十'?10:0;
            if(unit!=0){total+=Math.max(1,part)*unit;part=0;}
            else part=part*10+(Character.isDigit(c)?c-'0':"零一二三四五六七八九".indexOf(c));
        }
        return total+part;
    }
    void route(String words){
        String cmd=words.replaceAll("[ ，。！？]","");
        if(cmd.isEmpty())return;

        if(cmd.matches("^(状态汇总|谁在等.*|.*(几个|多少个)(任务|会话|在执行|待决策|正在运行).*)$")){
            int running=0,waiting=0;
            JSONArray rows=Watch.rows;
            for(int i=0;i<rows.length();i++){
                String s=state(rows.optJSONObject(i));
                if(s.equals("执行中"))running++;
                if(s.equals("待决策"))waiting++;
            }
            String summary=running+" 个执行中，"+waiting+" 个待决策";
            toast(summary);
            if(Watch.instance!=null&&Watch.instance.headset())Watch.instance.speak(summary);
            filter=waiting>0?"待决策":"执行中";search="";open("");return;
        }
        if(cmd.equals("测试环境排查")){enter("newTestQuery");return;}
        if(cmd.equals("线上排查")){
            enter("query");return;
        }
        if(cmd.equals("新建Codex")||cmd.equals("新建Pi")){enter("new"+cmd.substring(2));return;}
        if(cmd.equals("返回列表")){open("");return;}
        if(cmd.equals("查看待决策")){filter="待决策";search="";open("");return;}
        if(cmd.startsWith("切换到")&&cmd.length()>3){
            String name=cmd.substring(3);JSONObject match=null;
            JSONArray options=Watch.rows;
            int wanted=spokenNumber(name);
            if(wanted>0)for(int i=0;i<options.length();i++){
                String target=options.optJSONObject(i).optString("id");
                if(wanted==Watch.number(this,target)){enter(target);return;}
            }
            for(int i=0;i<options.length();i++){
                JSONObject t=options.optJSONObject(i);
                if(!Watch.label(this,t).equalsIgnoreCase(name)&&!t.optString("project").equalsIgnoreCase(name))continue;
                if(match!=null){toast("匹配多个会话，请选择");filter="全部";search=name;open("");return;}
                match=t;
            }
            if(match!=null)enter(match.optString("id"));else toast("没有找到该项目或别名");
            return;
        }
        if(input==null)open("hub");
        input.append(words);
        input.setSelection(input.length());
    }
}
