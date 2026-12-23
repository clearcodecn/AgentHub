package local.agenthub;

import android.app.*;
import android.content.*;
import android.media.*;
import android.os.*;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public class Watch extends Service {
    static volatile JSONObject delegation;
    static volatile JSONArray rows=new JSONArray(),orcaRows=new JSONArray();
    static volatile String status="正在连接";
    static volatile java.lang.ref.WeakReference<MainActivity> screen=new java.lang.ref.WeakReference<>(null);
    static volatile Watch instance;
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    private final Map<String,String> seen=new HashMap<>();
    final Map<String,String> spoken=new ConcurrentHashMap<>();
    private final Map<String,String> answered=new HashMap<>();
    private final Set<String> quietEnd=new HashSet<>();
    private String speakingId,speakingTag;
    private TextToSpeech voice;
    private volatile boolean ready;
    private NotificationManager notices;
    private static final String CHANNEL="hub", ALERT="decision";
    public IBinder onBind(Intent i){return null;}
    private Notification notification(String channel,String title,String body,String id){
        Intent i=new Intent(this,MainActivity.class).putExtra("target",id).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent open=PendingIntent.getActivity(this,id.hashCode(),i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,channel).setSmallIcon(R.drawable.mark).setContentTitle(title)
            .setContentText(body).setContentIntent(open).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(!id.isEmpty()).setOngoing(id.isEmpty()).build();
    }
    public void onCreate(){
        super.onCreate();
        notices=getSystemService(NotificationManager.class);
        notices.createNotificationChannel(new NotificationChannel(CHANNEL,"连接状态",NotificationManager.IMPORTANCE_LOW));
        notices.createNotificationChannel(new NotificationChannel(ALERT,"待决策",NotificationManager.IMPORTANCE_HIGH));
        startForeground(1,notification(CHANNEL,"Agent 管家","正在监听待决策消息",""));
        instance=this;
        voice=new TextToSpeech(this,s->{
            if(s==TextToSpeech.SUCCESS){
                voice.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                voice.setOnUtteranceProgressListener(new UtteranceProgressListener(){
                    public void onStart(String tag){}
                    public void onError(String tag){finishAlert(tag,false);}
                    public void onStop(String tag,boolean interrupted){finishAlert(tag,false);}
                    public void onDone(String tag){finishAlert(tag,true);}
                });
                ready=voice.setLanguage(Locale.SIMPLIFIED_CHINESE)>=0;
                if(ready)refresh();
            }
        });
        worker.scheduleWithFixedDelay(this::poll,0,5,TimeUnit.SECONDS);
    }
    static JSONObject find(String id){
        JSONObject primary=findIn(rows,id);
        return primary!=null?primary:findIn(orcaRows,id);
    }
    static JSONObject findIn(JSONArray list,String id){
        for(int i=0;i<list.length();i++)if(list.optJSONObject(i).optString("id").equals(id))return list.optJSONObject(i);
        return null;
    }
    static String label(Context c,JSONObject t){
        return c.getSharedPreferences("hub",0).getString(Servers.alias(c,t.optString("id")),t.optString("title"));
    }
    static int number(Context c,String id){
        SharedPreferences numbers=c.getSharedPreferences("sessionNumbers",0);
        String key="id/"+Servers.alias(c,id);
        synchronized(numbers){
            int n=numbers.getInt(key,0);
            if(n==0){
                n=numbers.getInt("last",0)+1;
                numbers.edit().putInt("last",n).putInt(key,n).apply();
            }
            return n;
        }
    }
    static String numbered(Context c,JSONObject row){
        return number(c,row.optString("id"))+"号 · "+label(c,row);
    }
    static String intro(Context c,JSONObject row){
        String id=row.optString("id");
        String alias=c.getSharedPreferences("hub",0).getString(Servers.alias(c,id),row.optString("project"));
        return number(c,id)+"号会话，"+row.optString("engine")+"，"+(alias.isEmpty()?"":alias+"，");
    }
    boolean speak(String text){
        return ready&&voice.speak(text,TextToSpeech.QUEUE_ADD,null,UUID.randomUUID().toString())==TextToSpeech.SUCCESS;
    }
    boolean headset(){
        for(AudioDeviceInfo d:getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_OUTPUTS)){
            int type=d.getType();
            if(type==AudioDeviceInfo.TYPE_BLUETOOTH_A2DP||type==AudioDeviceInfo.TYPE_BLE_HEADSET)return true;
        }
        return false;
    }
    void refresh(){if(!worker.isShutdown())worker.execute(this::poll);}
    private void finishAlert(String tag,boolean success){
        synchronized(Watch.class){
            if(tag==null||!tag.equals(speakingTag))return;
            String id=speakingId,key=spoken.get(id);
            speakingId=speakingTag=null;
            if(!success){spoken.remove(id);return;}
            MainActivity ui=screen.get();
            if(ui!=null&&tag.startsWith("ask/"))ui.runOnUiThread(()->{
                if(screen.get()==ui&&key!=null&&key.equals(spoken.get(id))&&headset())ui.offerReply(key);
            });
        }
    }
    private void clearAlert(String id){
        seen.remove(id);spoken.remove(id);notices.cancel(id,2);
        if(id.equals(speakingId)){
            speakingId=speakingTag=null;
            voice.stop();
        }
    }
    void resolved(String id,String key){
        synchronized(Watch.class){
            if(seen.containsKey(id)&&!key.equals(seen.get(id))&&!seen.get(id).startsWith("pending/"))return;
            answered.put(id,key);
            if(!id.equals("hub"))quietEnd.add(id);
            clearAlert(id);
        }
    }
    boolean silenceEnd(String id,JSONObject previous,JSONObject current){
        if("wait".equals(previous==null?"":previous.optString("state"))&&"run".equals(current.optString("state")))
            quietEnd.add(id);
        return "idle".equals(current.optString("state"))&&quietEnd.remove(id);
    }
    void alert(String id,String key,String title,String intro,JSONObject req){
        if(key.equals(answered.get(id))||req==null&&quietEnd.contains(id))return;
        if(seen.containsKey(id)&&!key.equals(seen.get(id)))clearAlert(id);
        if(!key.equals(seen.put(id,key)))
            notices.notify(id,2,notification(ALERT,title,"点按查看问题并回复",id));
        if(speakingTag!=null||key.equals(spoken.get(id))||!ready||!getSharedPreferences("hub",0).getBoolean("voice",true)||!headset())return;
        boolean ask=screen.get()!=null&&req!=null&&"answer".equals(req.optString("kind"))&&
            getSharedPreferences("hub",0).getBoolean("handsfree",false);
        String question=ask?req.optString("text"):"";
        String message=intro+(ask?question.substring(0,Math.min(160,question.length()))+"。请说回复内容，最后说确认发送。":"请打开管家回复。");
        spoken.put(id,key);
        speakingId=id;
        speakingTag=(ask?"ask/":"notice/")+UUID.randomUUID();
        if(voice.speak(message,TextToSpeech.QUEUE_ADD,null,speakingTag)!=TextToSpeech.SUCCESS){
            speakingId=speakingTag=null;
            spoken.remove(id,key);
        }
    }
    static synchronized void select(Context context,String url,boolean same){
        Servers.store(context).edit().putString("active",url).apply();
        if(!same){
            if(instance!=null)for(int i=0;i<rows.length();i++)instance.notices.cancel(rows.optJSONObject(i).optString("id"),3);
            rows=new JSONArray();orcaRows=new JSONArray();delegation=null;
        }
        status="正在连接";
        Watch service=instance;
        if(service==null)return;
        if(!same){
            for(String id:service.seen.keySet())service.notices.cancel(id,2);
            service.seen.clear();service.spoken.clear();service.answered.clear();service.quietEnd.clear();
            service.speakingId=service.speakingTag=null;service.voice.stop();
        }
        service.refresh();
    }
    private void poll(){
        String endpoint=Servers.active(this);
        try{
            JSONObject data=Api.call(this,"op","list");
            synchronized(Watch.class){
                if(!endpoint.equals(Servers.active(this)))return;
                applyList(data);
            }
        }catch(Exception e){
            synchronized(Watch.class){
                if(!endpoint.equals(Servers.active(this)))return;
                status="连接失败 · "+e.getMessage();
            }
        }
        MainActivity ui=screen.get();
        if(ui!=null)ui.runOnUiThread(ui::update);
    }
    static boolean ended(JSONObject previous,JSONObject current){
        return previous!=null&&"run".equals(previous.optString("state"))&&"idle".equals(current.optString("state"));
    }
    private void applyList(JSONObject data)throws JSONException {
            Map<String,JSONObject> previous=new HashMap<>();
            for(int i=0;i<rows.length();i++){
                JSONObject old=rows.optJSONObject(i);
                previous.put(old.optString("id"),old);
            }
            SharedPreferences prefs=getSharedPreferences("hub",0);
            JSONArray list=data.getJSONArray("rows");
            JSONArray orca=data.optJSONArray("orca");
            if(orca==null)orca=new JSONArray();
            if(!orca.toString().equals(orcaRows.toString()))orcaRows=orca;
            status=data.optString("error");
            if(!list.toString().equals(rows.toString()))rows=list;
            JSONObject confirmation=data.optJSONObject("confirmation");
            JSONObject candidate=confirmation==null?null:findIn(list,confirmation.optString("candidate"));
            Set<String> pending=new HashSet<>();
            int batch=confirmation==null?0:confirmation.optInt("batch");
            delegation=candidate==null&&batch<2?null:confirmation;
            if(batch>1){
                pending.add("hub");
                alert("hub",confirmation.optString("key"),"批量委派待确认","全局调度有"+batch+"项委派，请核对后确认。",null);
            }else if(candidate!=null){
                pending.add("hub");
                alert("hub",confirmation.optString("key"),numbered(this,candidate)+" · 委派等待确认",
                    "全局调度，准备委派给"+number(this,candidate.optString("id"))+"号会话，需要你确认。",null);
            }
            for(int i=0;i<list.length();i++){
                JSONObject t=list.getJSONObject(i);
                String id=t.getString("id");
                if(!"wait".equals(t.optString("state"))){
                    boolean silent=silenceEnd(id,previous.get(id),t);
                    if(ended(previous.get(id),t)&&prefs.getBoolean("notifyEnd",true)){
                        notices.notify(id,3,notification(CHANNEL,numbered(this,t),"本轮已结束，点按查看执行结果",id));
                        if(!silent&&prefs.getBoolean("voice",true)&&headset())speak(intro(this,t)+"本轮已结束，请查看结果。");
                    }else if("run".equals(t.optString("state")))notices.cancel(id,3);
                    continue;
                }
                notices.cancel(id,3);
                JSONObject req=t.optJSONObject("request");
                if(req==null&&quietEnd.contains(id))continue;
                pending.add(id);
                String key=req==null?"pending/"+id:req.optString("key");
                alert(id,key,numbered(this,t)+" 等待决策",intro(this,t)+"需要你确认。",req);
            }
            for(String id:new HashSet<>(seen.keySet()))if(!pending.contains(id)){
                clearAlert(id);
            }
    }
    public void onDestroy(){
        instance=null;worker.shutdownNow();voice.stop();voice.shutdown();super.onDestroy();
    }
}
