package local.agenthub;

import android.content.Context;
import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import javax.net.ssl.*;
import org.json.*;
import java.util.function.Consumer;

final class Api {
    static String signature(String key,String prefix,byte[] bytes) throws Exception {
        javax.crypto.Mac mac=javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(key.getBytes("UTF-8"),"HmacSHA256"));
        mac.update(prefix.getBytes("UTF-8"));
        StringBuilder value=new StringBuilder(prefix);
        for(byte b:mac.doFinal(bytes))value.append(Integer.toHexString((b&255)+256).substring(1));
        return value.toString();
    }
    private static SSLSocketFactory tls;
    private static synchronized SSLSocketFactory factory(Context c) throws Exception {
        if(tls!=null)return tls;
        KeyStore store=KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null);
        try(InputStream pem=c.getResources().openRawResource(R.raw.host)){
            store.setCertificateEntry("host",CertificateFactory.getInstance("X509").generateCertificate(pem));
        }
        TrustManagerFactory trust=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(store);
        SSLContext ctx=SSLContext.getInstance("TLS");
        ctx.init(null,trust.getTrustManagers(),null);
        return tls=ctx.getSocketFactory();
    }
    static final class Stream {
        private volatile boolean closed;
        private volatile HttpsURLConnection connection;
        void close(){
            closed=true;
            HttpsURLConnection conn=connection;
            if(conn!=null)new Thread(conn::disconnect,"close-stream").start();
        }
        void listen(Context c,String id,Consumer<JSONObject> emit){
            String endpoint=Servers.active(c);
            new Thread(()->{
                while(!closed){
                    try{
                        connection=connect(c,endpoint,"op","stream","id",id);
                        if(closed)return;
                        try(BufferedReader reader=new BufferedReader(new InputStreamReader(connection.getInputStream(),"UTF-8"))){
                            String line;
                            while(!closed&&(line=reader.readLine())!=null){
                                JSONObject event=new JSONObject(line);
                                if(event.has("id"))emit.accept(event);
                            }
                        }
                    }catch(Exception ignored){
                        // Refresh via chat history until the stream reconnects.
                    }finally{
                        if(connection!=null)connection.disconnect();
                        connection=null;
                    }
                    if(!closed){
                        emit.accept(new JSONObject(java.util.Collections.singletonMap("disconnected",true)));
                        android.os.SystemClock.sleep(2500);
                    }
                }
            },"agent-stream").start();
        }
    }
    static String gatewayAuth(Context c,String endpoint) throws IOException {
        if(!Servers.TUNNEL.equals(endpoint))return null;
        File file=new File(c.getFilesDir(),"gateway");
        if(!file.isFile())throw new IOException("尚未配对公网入口，请连接宿主重新配对");
        String password=new String(Files.readAllBytes(file.toPath()),"UTF-8").trim();
        if(!password.matches("[0-9a-f]{64}"))throw new IOException("公网凭据无效，请重新配对");
        return "Basic "+java.util.Base64.getEncoder().encodeToString(("agenthub:"+password).getBytes("UTF-8"));
    }
    private static HttpsURLConnection connect(Context c,String endpoint,String... pairs) throws Exception {
        JSONObject data=new JSONObject();
        for(int i=0;i<pairs.length;i+=2)data.put(pairs[i],pairs[i+1]);
        String key;
        if(Servers.builtIn(endpoint)){
            File token=new File(c.getFilesDir(),"token");
            if(!token.exists())throw new IOException("请通过 USB 配对这台手机");
            key=new String(Files.readAllBytes(token.toPath()),"UTF-8").trim();
        }else key=Servers.store(c).getString("key/"+endpoint,"");
        if(key.isEmpty())throw new IOException("缺少服务端密钥");
        HttpsURLConnection conn=(HttpsURLConnection)new URL(endpoint).openConnection(Proxy.NO_PROXY);
        if(Servers.LAN.equals(endpoint))conn.setSSLSocketFactory(factory(c));
        conn.setConnectTimeout(Servers.LAN.equals(endpoint)?4500:10000);
        boolean upload=!data.optString("image").isEmpty();
        conn.setReadTimeout(upload?120000:data.optString("op").matches("dispatch|draftWorkflow|workflow")?85000:22000);
        conn.setInstanceFollowRedirects(false);

        conn.setRequestProperty("Content-Type","application/json");
        conn.setDoOutput(true);
        byte[] bytes=data.toString().getBytes("UTF-8");
        if(Servers.LAN.equals(endpoint))conn.setRequestProperty("Authorization","Bearer "+key);
        else{
            String auth=gatewayAuth(c,endpoint);
            if(auth!=null)conn.setRequestProperty("Authorization",auth);
            String prefix=System.currentTimeMillis()+"."+java.util.UUID.randomUUID()+".";
            conn.setRequestProperty("X-AgentHub-Signature",signature(key,prefix,bytes));
        }
        conn.setFixedLengthStreamingMode(bytes.length);
        try(OutputStream out=conn.getOutputStream()){out.write(bytes);}
        catch(IOException e){conn.disconnect();throw e;}
        return conn;
    }
    static JSONObject call(Context c,String... pairs) throws Exception {
        return at(c,Servers.active(c),pairs);
    }
    static JSONObject at(Context c,String endpoint,String... pairs) throws Exception {
        return read(connect(c,endpoint,pairs));
    }
    static void probe(Context c,String endpoint) throws Exception {
        JSONObject response=read(connect(c,endpoint,"op","ping"));
        if(!"AgentHub".equals(response.optString("service")))throw new IOException("服务端不兼容");
        if(!response.optBoolean("ready"))throw new IOException("宿主 Codex 未连接");
    }
    private static JSONObject read(HttpsURLConnection conn)throws Exception {
        try{
            int status=conn.getResponseCode();
            if(status==401)throw new IOException("公网认证失败，请检查设备配对");
            if(status==403)throw new IOException("请检查配对密钥和手机时间");
            if(status!=200&&status!=400)throw new IOException("服务端返回 HTTP "+status);
            try(InputStream in=status==200?conn.getInputStream():conn.getErrorStream()){
                JSONObject result=new JSONObject(new String(in.readAllBytes(),"UTF-8"));
                if(status!=200)throw new IOException(result.optString("error"));
                return result;
            }
        }finally{conn.disconnect();}
    }
}
