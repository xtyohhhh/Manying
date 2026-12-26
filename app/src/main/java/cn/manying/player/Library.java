package cn.manying.player;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Keep media in the system document provider. Only the small editable script is stored privately. */
final class Library {
    static final String DEMO="preview";
    static final class Work {
        String id, name, video, subtitle;
        long position, duration, last;
        int count;
        Work(String key,String title,String media,String caption) {
            id=key;name=title;video=media;subtitle=caption;last=System.currentTimeMillis();
        }
        boolean demo(){return DEMO.equals(id);}
    }

    private final Context context;
    private final SharedPreferences prefs;
    private final File base;
    Library(Context c){
        context=c.getApplicationContext();
        prefs=context.getSharedPreferences("shelf",Context.MODE_PRIVATE);
        base=new File(context.getFilesDir(),"scripts");
        if(!base.exists())base.mkdirs();
    }
    private AtomicFile storage(Work w){
        if(!w.id.matches("[A-Za-z0-9_-]{1,70}"))throw new IllegalArgumentException("无效的工程编号");
        return new AtomicFile(new File(base,w.id+".json"));
    }
    Work find(String id) {
        if(id==null)return null;
        try {
            String json=prefs.getString("work."+id,"");
            if(!json.isEmpty()){
                JSONObject o=new JSONObject(json);
                Work w=new Work(id,o.getString("name"),o.getString("video"),o.getString("source"));
                w.position=o.optLong("position");w.duration=o.optLong("duration");
                w.last=o.optLong("last");w.count=o.optInt("count");
                return w;
            }
        } catch(JSONException ignored) { }
        if(DEMO.equals(id))return new Work(DEMO,"末班车","asset:///studio/demo.mp4","原创示例");
        return null;
    }
    List<Work> history(){
        ArrayList<Work> list=new ArrayList<>();
        for(String k:prefs.getAll().keySet())if(k.startsWith("work.")){
            Work w=find(k.substring(5));
            if(w!=null&&!w.demo())list.add(w);
        }
        list.sort((a,b)->Long.compare(b.last,a.last));
        return list;
    }
    void remember(Work w){
        try {
            String encoded=new JSONObject().put("name",w.name).put("video",w.video)
                    .put("source",w.subtitle).put("position",w.position).put("duration",w.duration)
                    .put("last",w.last).put("count",w.count).toString();
            prefs.edit().putString("work."+w.id,encoded).apply();
        } catch(JSONException e){throw new IllegalStateException(e);}
    }
    void forget(Work w) {
        prefs.edit().remove("work."+w.id).apply();
        storage(w).delete();
        if(!w.demo()){
            for(Work item:history())if(item.video.equals(w.video))return;
            try {
                context.getContentResolver().releasePersistableUriPermission(Uri.parse(w.video),Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch(RuntimeException ignored){ }
        }
    }
    void save(Work w,Script script) throws IOException {
        AtomicFile f=storage(w);
        if(script.size()==0){w.count=0;remember(w);return;}
        String body=ScriptIO.encode(script);
        FileOutputStream out=f.startWrite();
        try{
            out.write(body.getBytes(StandardCharsets.UTF_8));
            f.finishWrite(out);
        }catch(IOException e){f.failWrite(out);throw e;}
        w.count=script.size();
        remember(w);
    }
    Script load(Work w) throws IOException {
        if(w.count==0 && !w.demo())return new Script();
        if(w.demo() && w.count==0){
            try(InputStream in=context.getAssets().open("studio/demo.manying.json")){return ScriptIO.load(in);}
        }
        try(InputStream in=storage(w).openRead()){return ScriptIO.load(in);}
    }
    String filename(Uri uri) {
        try(Cursor c=context.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null && c.moveToFirst()&&!c.isNull(0)) return c.getString(0);
        } catch(RuntimeException ignored) { }
        String last=uri.getLastPathSegment();
        return last==null?"本地文件":last.substring(last.lastIndexOf('/')+1);
    }
    static String title(String name){
        int dot=name.lastIndexOf('.');
        return dot>0?name.substring(0,dot):name;
    }
    boolean video(Uri uri,String name) {
        String n=name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".ass")||n.endsWith(".ssa")||n.endsWith(".srt")||n.endsWith(".vtt")||n.endsWith(".json")) return false;
        String type=context.getContentResolver().getType(uri);
        return (type!=null&&type.startsWith("video/"))||n.matches(".*\\.(mkv|mp4|m4v|mov|webm|3gp|ts)");
    }
    Script readScript(Uri uri) throws IOException {
        try(InputStream in=context.getContentResolver().openInputStream(uri)){return ScriptIO.load(in);}
    }
    Script embedded(Uri uri,String file){
        if(file.toLowerCase(Locale.ROOT).endsWith(".mkv")){
            try {
                ParcelFileDescriptor descriptor=context.getContentResolver().openFileDescriptor(uri,"r");
                if(descriptor!=null)try(FileInputStream in=new ParcelFileDescriptor.AutoCloseInputStream(descriptor)){
                    Script track=MatroskaText.read(in.getChannel());
                    if(track!=null)return track;
                }
            } catch(IOException|RuntimeException unsupported) {
                // A non-seekable or unusual container can still be played by Media3.
            }
        }
        return new Script();
    }
    void export(Uri uri,Script script) throws IOException {
        byte[] data=ScriptIO.encode(script).getBytes(StandardCharsets.UTF_8);
        try(OutputStream stream=context.getContentResolver().openOutputStream(uri,"wt")){
            if(stream==null)throw new IOException("目标目录不能写入");
            stream.write(data);
        }
    }
}
