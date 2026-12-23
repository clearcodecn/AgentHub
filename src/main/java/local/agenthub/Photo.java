package local.agenthub;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.util.Base64;
import java.io.*;

final class Photo {
    final Bitmap preview;
    final String data;
    Photo(Context context,Uri uri) throws IOException {
        Bitmap bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.getContentResolver(),uri),(decoder,info,src)->{
            int w=info.getSize().getWidth(),h=info.getSize().getHeight();
            double scale=Math.min(1,2048.0/Math.max(w,h));
            decoder.setTargetSize(Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale)));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
        if(bitmap.hasAlpha()){
            Bitmap paper=Bitmap.createBitmap(bitmap.getWidth(),bitmap.getHeight(),Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(paper);canvas.drawColor(Color.WHITE);canvas.drawBitmap(bitmap,0,0,null);
            bitmap=paper;
        }
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        for(int quality:new int[]{90,75,55}){
            bytes.reset();
            if(!bitmap.compress(Bitmap.CompressFormat.JPEG,quality,bytes))throw new IOException("无法处理图片");
            if(bytes.size()<=2097152)break;
        }
        if(bytes.size()>2097152)throw new IOException("图片过大，请裁剪后重试");
        data=Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP);
        preview=android.media.ThumbnailUtils.extractThumbnail(bitmap,180,180);
    }
}
