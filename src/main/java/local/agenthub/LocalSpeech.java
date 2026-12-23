package local.agenthub;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.*;
import android.os.*;
import android.util.Log;
import com.k2fsa.sherpa.onnx.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.BiConsumer;

final class LocalSpeech {
    private static final int RATE=16000;
    private final Context app;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private OnlineRecognizer recognizer;
    private volatile int generation;
    private volatile boolean finish;

    LocalSpeech(Context context){app=context.getApplicationContext();}

    void cancel(){generation++;}
    void finish(){finish=true;}
    void close(){
        cancel();
        worker.execute(()->{if(recognizer!=null)recognizer.release();});
        worker.shutdown();
    }
    private void load(){
        if(recognizer!=null)return;
        OnlineRecognizerConfig cfg=new OnlineRecognizerConfig();
        cfg.getModelConfig().getZipformer2Ctc().setModel("asr/model.int8.onnx");
        cfg.getModelConfig().setTokens("asr/tokens.txt");
        cfg.getModelConfig().setNumThreads(2);
        cfg.getEndpointConfig().getRule1().setMinTrailingSilence(8f);
        cfg.getEndpointConfig().getRule2().setMinTrailingSilence(1.5f);
        cfg.getEndpointConfig().getRule3().setMinUtteranceLength(30f);
        recognizer=new OnlineRecognizer(app.getAssets(),cfg);
    }
    private boolean bluetooth(AudioDeviceInfo d){
        return d!=null&&(d.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_SCO||d.getType()==AudioDeviceInfo.TYPE_BLE_HEADSET);
    }
    private void notify(int current,Consumer<String> callback,String value){
        main.post(()->{if(current==generation)callback.accept(value);});
    }
    void start(BiConsumer<String,String> progress,Consumer<String> done,Consumer<String> error){
        int current=++generation;
        finish=false;
        worker.execute(()->{
            AudioManager audio=app.getSystemService(AudioManager.class);
            AudioRecord record=null;
            OnlineStream stream=null;
            boolean selected=false;
            try{
                load();
                if(current!=generation)return;
                stream=recognizer.createStream("");
                if(app.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)
                    throw new SecurityException();
                for(AudioDeviceInfo device:audio.getAvailableCommunicationDevices()){
                    if(bluetooth(device)&&audio.getMode()==AudioManager.MODE_NORMAL){
                        selected=audio.setCommunicationDevice(device);
                        break;
                    }
                }
                if(selected){
                    for(int n=0;n<18&&!bluetooth(audio.getCommunicationDevice())&&current==generation;n++)
                        SystemClock.sleep(75);
                    if(!bluetooth(audio.getCommunicationDevice())){
                        audio.clearCommunicationDevice();selected=false;
                    }
                }
                if(current!=generation)return;
                int size=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
                record=new AudioRecord(selected?MediaRecorder.AudioSource.VOICE_COMMUNICATION:MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(16000,size*2));
                record.startRecording();
                if(record.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException();
                String source="",partial="";
                short[] buffer=new short[1600];
                for(int total=0;current==generation&&!finish&&total<RATE*30;){
                    int count=record.read(buffer,0,buffer.length);
                    if(count<=0)throw new IllegalStateException();
                    total+=count;
                    String route=bluetooth(record.getRoutedDevice())?"蓝牙耳机":"手机麦克风";
                    float[] samples=new float[count];
                    for(int i=0;i<count;i++)samples[i]=buffer[i]/32768f;
                    stream.acceptWaveform(samples,RATE);
                    while(recognizer.isReady(stream))recognizer.decode(stream);
                    String text=recognizer.getResult(stream).getText().trim();
                    if(!route.equals(source)||!text.equals(partial)){
                        source=route;partial=text;
                        main.post(()->{if(current==generation)progress.accept(route,text);});
                    }
                    if(recognizer.isEndpoint(stream))break;
                }
                if(current!=generation)return;
                record.stop();
                stream.acceptWaveform(new float[RATE/2],RATE);
                stream.inputFinished();
                while(recognizer.isReady(stream))recognizer.decode(stream);
                String result=recognizer.getResult(stream).getText().trim();
                if(result.isEmpty())notify(current,error,"没听清，请靠近"+source+"再试一次");
                else notify(current,done,result);
            }catch(SecurityException e){
                notify(current,error,"请在系统设置中允许使用麦克风");
            }catch(RuntimeException|LinkageError e){
                Log.e("AgentVoice","Offline recognition failed",e);
                notify(current,error,recognizer==null?"离线模型加载失败":"录音中断，请检查麦克风是否被占用");
            }finally{
                if(record!=null)record.release();
                if(selected)audio.clearCommunicationDevice();
                if(stream!=null)stream.release();
            }
        });
    }
}
