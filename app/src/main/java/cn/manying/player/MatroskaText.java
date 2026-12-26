package cn.manying.player;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Optional read-only Matroska importer, limited to uncompressed text tracks.
 * Stream the element headers and seek over the audio and video payloads.
 * On unsupported input return to the normal Media3 playback path.
 * https://www.matroska.org/technical/subtitles.html
 * https://www.matroska.org/technical/elements.html
 */
final class MatroskaText {
    private static final long SEGMENT=0x18538067,INFO=0x1549a966,TRACKS=0x1654ae6b,CLUSTER=0x1f43b675;
    private static final int LIMIT=1800000;
    private final FileChannel file;
    private final ByteBuffer buffer=ByteBuffer.allocate(16384);
    private final long length;
    private final long deadline;
    private long offset=-1, pos, scale=1000000;
    private int elements,total;
    private Track selected;
    private final List<Block> blocks=new ArrayList<>();

    static final class Track {
        String codec="",lang="";
        long number,kind,defaultNs;
        boolean unsupported,primary=true;
        int rank(){
            String l=lang.toLowerCase(Locale.ROOT);
            return (l.equals("chi")||l.equals("zho")||l.startsWith("zh")?20:0)
                    +(primary?4:0)+(codec.endsWith("ASS")?1:0);
        }
        boolean text(){
            return !unsupported && kind==17 && number>0 &&
                    (codec.equals("S_TEXT/ASS")||codec.equals("S_TEXT/SSA")||codec.equals("S_TEXT/UTF8"));
        }
    }
    private static final class Block {
        long start,duration;
        String data;
    }
    private static final class Element {
        final long id,start,end;
        Element(long id,long start,long end){this.id=id;this.start=start;this.end=end;}
    }

    private MatroskaText(FileChannel file) throws IOException {
        this.file=file;
        length=file.size();
        deadline=System.nanoTime()+8_000_000_000L;
        buffer.limit(0);
    }
    static Script read(FileChannel input) throws IOException {
        return new MatroskaText(input).read();
    }
    private int next() throws IOException {
        if(pos<0 || pos>=length)throw new EOFException();
        if(offset<0 || pos<offset || pos>=offset+buffer.limit()){
            offset=pos;
            buffer.clear();
            file.position(offset);
            if(file.read(buffer)<=0)throw new EOFException();
            buffer.flip();
        }
        return buffer.get((int)(pos++-offset))&255;
    }
    private long integer(long size) throws IOException {
        if(size<1||size>8)throw new IOException("无效的轨道数值");
        long value=0;
        for(int i=0;i<size;i++)value=(value<<8)|next();
        if(value<0)throw new IOException("数值过大");
        return value;
    }
    private long vint(boolean id) throws IOException {
        int first=next(),mask=128,n=1;
        while((first&mask)==0 && mask!=0){mask>>=1;n++;}
        if(mask==0 || (id&&n>4))throw new IOException("不是受支持的容器");
        long v=id?first:first&(mask-1);
        for(int i=1;i<n;i++)v=(v<<8)|next();
        return !id&&v==((1L<<(n*7))-1)?-1:v;
    }
    private Element element(long at,long end) throws IOException {
        if(++elements>LIMIT || ((elements&1023)==0 && (System.nanoTime()>deadline||Thread.currentThread().isInterrupted())))
            throw new IOException("内封轨解析超出限制");
        pos=at;
        long id=vint(true),size=vint(false);
        if(size<0&&id==SEGMENT)size=end-pos;
        if(pos>end||size<0||size>end-pos)throw new EOFException();
        return new Element(id,pos,pos+size);
    }
    private String string(long size,int max) throws IOException {
        if(size<0||size>max)throw new IOException("内封文字段超限");
        byte[] bytes=new byte[(int)size];
        for(int i=0;i<size;i++)bytes[i]=(byte)next();
        return new String(bytes,StandardCharsets.UTF_8).replace("\u0000","");
    }
    private void info(Element master) throws IOException {
        for(long i=master.start;i<master.end;){
            Element e=element(i,master.end);i=e.end;
            if(e.id==0x2ad7b1)scale=integer(e.end-e.start);
        }
        if(scale<=0||scale>1_000_000_000L)throw new IOException("时间单位无效");
    }
    private void tracks(Element master) throws IOException {
        for(long i=master.start;i<master.end;){
            Element entry=element(i,master.end);i=entry.end;
            if(entry.id!=0xae)continue;
            Track t=new Track();
            for(long j=entry.start;j<entry.end;){
                Element e=element(j,entry.end);j=e.end;
                long n=e.end-e.start;
                if(e.id==0xd7)t.number=integer(n);
                else if(e.id==0x83)t.kind=integer(n);
                else if(e.id==0x86)t.codec=string(n,96);
                else if(e.id==0x22b59c||e.id==0x22b59d)t.lang=string(n,64);
                else if(e.id==0x88)t.primary=integer(n)!=0;
                else if(e.id==0x23e383)t.defaultNs=integer(n);
                else if(e.id==0x6d80||e.id==0x23314f)t.unsupported=true;
            }
            if(t.text()&&(selected==null||t.rank()>selected.rank()))selected=t;
        }
    }
    private long millis(long ticks) throws IOException {
        double d=(double)ticks*scale/1000000;
        if(!Double.isFinite(d)||d>Script.MAX_MS||d< -60000)throw new IOException("字幕时间戳不受支持");
        return Math.round(d);
    }
    private void block(Element e,long base,long duration) throws IOException {
        pos=e.start;
        if(vint(false)!=selected.number)return;
        if(pos+3>e.end)throw new EOFException();
        int delta=(short)((next()<<8)|next());
        int flags=next();
        if((flags&6)!=0)throw new IOException("不支持合帧字幕");
        long len=e.end-pos;
        if(len<1)return;
        if(len>65536||blocks.size()>=Script.MAX_LINES||len>Subtitles.MAX_BYTES-total)
            throw new IOException("字幕轨超限");
        Block b=new Block();
        b.start=Math.max(0,millis(base+delta));
        b.duration=duration>0?millis(duration):selected.defaultNs/1000000;
        b.data=string(len,65536);total+=(int)len;
        blocks.add(b);
    }
    private void cluster(Element cluster) throws IOException {
        long start=-1;
        for(long j=cluster.start;j<cluster.end;){
            Element f=element(j,cluster.end);j=f.end;
            if(f.id==0xe7)start=integer(f.end-f.start);
            if(f.id==0xa3){
                if(start<0)throw new IOException("缺少分段时间");
                block(f,start,0);
            }else if(f.id==0xa0){
                Element b=null;long duration=0;
                for(long k=f.start;k<f.end;){
                    Element child=element(k,f.end);k=child.end;
                    if(child.id==0xa1)b=child;
                    if(child.id==0x9b)duration=integer(child.end-child.start);
                }
                if(b!=null&&start>=0)block(b,start,duration);
            }
        }
    }
    private Script read() throws IOException {
        if(length<8)return null;
        Element first=element(0,length);
        if(first.id!=0x1a45dfa3)return null;
        Element seg=null;
        for(long i=first.end;i<length;){
            Element e=element(i,length);i=e.end;
            if(e.id==SEGMENT){seg=e;break;}
        }
        if(seg==null)return null;
        for(long i=seg.start;i<seg.end;){
            Element e=element(i,seg.end);i=e.end;
            if(e.id==INFO)info(e);
            else if(e.id==TRACKS)tracks(e);
            else if(e.id==CLUSTER){
                if(selected==null)return null;
                cluster(e);
            }
        }
        if(blocks.isEmpty())return null;
        blocks.sort(Comparator.comparingLong(b->b.start));
        Script script=new Script();
        for(int i=0;i<blocks.size();i++){
            Block b=blocks.get(i);
            long end=b.duration>0?b.start+b.duration:
                    i+1<blocks.size()?blocks.get(i+1).start:b.start+3000;
            if(selected.codec.equals("S_TEXT/UTF8"))
                Subtitles.add(script,b.start,end,b.data.trim(),"","",Script.DIALOGUE,false);
            else {
                String[] f=b.data.split(",",9);
                if(f.length!=9)throw new IOException("字幕字段不完整");
                Subtitles.assLine(script,b.start,end,f[2].trim().toLowerCase(Locale.ROOT),f[3].trim(),f[8]);
            }
        }
        if(script.size()==0)return null;
        script.index();
        return script;
    }
}
