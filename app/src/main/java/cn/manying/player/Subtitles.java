package cn.manying.player;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.*;

/** Extract text only. No drawing instruction, font attachment or external URL is executed. */
public final class Subtitles {
    static final int MAX_BYTES=8*1024*1024;
    private static final Pattern STAMP=Pattern.compile("^(?:(\\d{1,3}):)?(\\d{1,2}):(\\d{1,2})[.,](\\d{1,3})$");
    private static final Pattern OVERRIDE=Pattern.compile("\\{[^{}]*\\}");
    private static final Pattern DRAW=Pattern.compile("\\\\p(\\d+)");
    private static final Pattern KANA=Pattern.compile("[\\u3041-\\u309F\\u30A1-\\u30FF]");
    private static final Pattern HAN=Pattern.compile("[\\u4e00-\\u9fff]");
    private static final Pattern LATIN=Pattern.compile("[a-zA-Z]{3,}");

    static String read(InputStream stream) throws IOException {
        if(stream==null) throw new IOException("无法打开所选文件");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] b=new byte[16384];
        for(int n;(n=stream.read(b))!=-1;) {
            if(out.size()+n>MAX_BYTES) throw new IOException("字幕或工程超过 8 MB，请先按集拆分");
            out.write(b,0,n);
        }
        byte[] raw=out.toByteArray();
        if(raw.length>=2 && ((raw[0]==-1 && raw[1]==-2)||(raw[0]==-2 && raw[1]==-1)))
            return new String(raw,StandardCharsets.UTF_16);
        for(Charset encoding:new Charset[]{StandardCharsets.UTF_8,Charset.forName("GB18030")}) {
            try {
                return encoding.newDecoder().decode(ByteBuffer.wrap(raw)).toString().replace("\uFEFF","");
            } catch(CharacterCodingException ignored) { }
        }
        throw new IOException("字幕编码无法读取，请另存为 UTF-8");
    }
    static long ms(String stamp) {
        Matcher m=STAMP.matcher(stamp.trim());
        if(!m.matches()) return -1;
        int h=m.group(1)==null?0:Integer.parseInt(m.group(1));
        int min=Integer.parseInt(m.group(2)),s=Integer.parseInt(m.group(3));
        if(min>59 || s>59) return -1;
        return ((h*60L+min)*60+s)*1000+Integer.parseInt((m.group(4)+"00").substring(0,3));
    }
    static Script parse(String text) throws IOException {
        String clean=text.replace("\uFEFF","").replace("\r\n","\n").replace('\r','\n');
        Script script=new Script();
        if(Pattern.compile("(?im)^[ \\t]*(?:\\[events\\]|dialogue:)").matcher(clean).find())
            ass(clean,script);
        else timedText(clean,script);
        if(script.size()==0) throw new IOException("没有读到有效台词，请检查 ASS、SRT 或 VTT 文件");
        script.index();
        return script;
    }

    private static void ass(String text,Script script) throws IOException {
        List<String> fields=Arrays.asList("layer","start","end","style","name","marginl","marginr","marginv","effect","text");
        boolean inEvents=true;
        try(BufferedReader in=new BufferedReader(new StringReader(text))) {
            for(String row;(row=in.readLine())!=null;) {
                row=row.trim();
                if(row.startsWith("[")) { inEvents=row.equalsIgnoreCase("[Events]"); continue; }
                if(!inEvents) continue;
                if(row.regionMatches(true,0,"Format:",0,7) && row.length()<2048) {
                    String[] parts=row.substring(7).toLowerCase(Locale.ROOT).trim().split("\\s*,\\s*");
                    if(parts.length<=32 && parts[parts.length-1].equals("text")) fields=Arrays.asList(parts);
                    continue;
                }
                if(!row.regionMatches(true,0,"Dialogue:",0,9)) continue;
                String[] parts=row.substring(9).split(",",fields.size());
                if(parts.length<fields.size() || row.length()>65536) {script.skipped++; continue;}
                String style=field(fields,parts,"style").toLowerCase(Locale.ROOT);
                String who=field(fields,parts,"name");
                if(who.isEmpty()) who=field(fields,parts,"actor");
                String raw=parts[parts.length-1];
                long start=ms(field(fields,parts,"start")),end=ms(field(fields,parts,"end"));
                assLine(script,start,end,style,who,raw);
            }
        }
    }

    static void assLine(Script script,long start,long end,String style,String who,String raw) throws IOException {
        boolean top=style.endsWith("up")||style.contains("上方")||raw.contains("\\an8");
        String body=cleanAss(raw),alt="";
        int split=body.indexOf('\n');
        // Keep same-language line wraps intact. A font switch often separates bilingual lines.
        if(split>0 && (raw.contains("\\N{\\fn") || isTranslation(body.substring(0,split),body.substring(split+1)))) {
            alt=body.substring(split+1).trim();
            body=body.substring(0,split).trim();
        }
        add(script,start,end,body,alt,who,kind(style),top);
    }
    private static boolean isTranslation(String first,String second) {
        return (KANA.matcher(second).find()&&!KANA.matcher(first).find()) ||
                (HAN.matcher(first).find()&&!HAN.matcher(second).find()&&LATIN.matcher(second).find());
    }
    private static int kind(String style) {
        if(style.matches("^(op|ed|in)([. _-].*|\\d*)$")||style.contains("歌词")||style.contains("karaoke"))
            return Script.SONG;
        if(style.matches("^(mianze|title|logo|staff|signs?|credits?|注释|标题)([. _-].*)?$"))
            return Script.NOTE;
        return Script.DIALOGUE;
    }
    private static String field(List<String> fields,String[] parts,String name) {
        int i=fields.indexOf(name);
        return i<0||i>=parts.length?"":parts[i].trim();
    }
    private static String cleanAss(String raw) {
        Matcher m=OVERRIDE.matcher(raw);
        boolean drawing=false;
        int at=0;
        StringBuilder b=new StringBuilder();
        while(m.find()) {
            if(!drawing) b.append(raw,at,m.start());
            Matcher d=DRAW.matcher(m.group());
            while(d.find()) drawing=!d.group(1).equals("0");
            at=m.end();
        }
        if(!drawing) b.append(raw.substring(at));
        return b.toString().replace("\\N","\n").replace("\\n","\n").replace("\\h"," ").trim();
    }

    private static void timedText(String text,Script script) throws IOException {
        try(BufferedReader in=new BufferedReader(new StringReader(text))) {
            for(String row;(row=in.readLine())!=null;) {
                int p=row.indexOf("-->");
                if(p<0) continue;
                long start=ms(row.substring(0,p)),end=ms(row.substring(p+3).trim().split("\\s+",2)[0]);
                StringBuilder body=new StringBuilder();
                String who="";
                while((row=in.readLine())!=null&&!row.trim().isEmpty()) {
                    row=row.trim();
                    if(row.startsWith("<v ") && row.indexOf('>')>3) who=row.substring(3,row.indexOf('>'));
                    if(body.length()!=0) body.append('\n');
                    body.append(row.replaceAll("<[^<>]+>","").replace("&lt;","<").replace("&gt;",">").replace("&amp;","&"));
                }
                add(script,start,end,body.toString().trim(),"",who,Script.DIALOGUE,false);
            }
        }
    }
    static void add(Script s,long begin,long end,String text,String alt,String name,int kind,boolean top) throws IOException {
        if(begin<0 || end<=begin || end>Script.MAX_MS || text.isEmpty() ||
                text.length()>Script.MAX_TEXT || alt.length()>Script.MAX_TEXT) {s.skipped++; return;}
        if(s.size()>=Script.MAX_LINES) throw new IOException("单个文件最多支持三万条台词");
        String id=kind==Script.DIALOGUE?s.ensurePerson(name):"";
        s.lines.add(new Script.Line(begin,end,text,alt,id,kind,top));
    }
}
