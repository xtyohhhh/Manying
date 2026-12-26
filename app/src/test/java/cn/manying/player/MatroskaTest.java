package cn.manying.player;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

/** Synthetic EBML fixtures: no real films or subtitle text are needed in version control. */
public class MatroskaTest {
    @Rule public TemporaryFolder folder=new TemporaryFolder();
    private byte[] seq(Object... parts)throws IOException{
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        for(Object p:parts) {
            if(p instanceof String)b.write(((String)p).getBytes(StandardCharsets.UTF_8));
            else if(p instanceof Integer)b.write((Integer)p);
            else b.write((byte[])p);
        }
        return b.toByteArray();
    }
    private byte[] elem(int id,Object... data)throws IOException{
        byte[] payload=seq(data);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(int j=3;j>=0;j--)if((id>>>(8*j))!=0)out.write(id>>>(8*j));
        if(payload.length<127)out.write(128+payload.length);
        else{out.write(64+(payload.length>>>8));out.write(payload.length);}
        out.write(payload);
        return out.toByteArray();
    }
    private byte[] fixture(String format,String text)throws IOException{
        return seq(elem(0x1a45dfa3),elem(0x18538067,
            elem(0x1549a966,elem(0x2ad7b1,15,66,64)),
            elem(0x1654ae6b,elem(0xae,elem(0xd7,2),elem(0x83,17),elem(0x86,format))),
            elem(0x1f43b675,elem(0xe7,3,232),
                elem(0xa3,129,0,0,0,1,2,3),
                elem(0xa0,elem(0xa1,130,255,246,0,text),elem(0x9b,2,0)))));
    }
    private Script read(byte[] data)throws IOException{
        File f=folder.newFile();
        try(FileOutputStream out=new FileOutputStream(f)){out.write(data);}
        try(FileInputStream in=new FileInputStream(f)){return MatroskaText.read(in.getChannel());}
    }
    @Test public void dialogueWithCommaAndNegativeRelativeTimestamp()throws Exception{
        Script s=read(fixture("S_TEXT/ASS","0,0,Default,甲,0,0,0,,你好,今天\\N{\\fnDemo}こんにちは"));
        Script.Line l=s.lines.get(0);
        assertEquals(990,l.start);assertEquals(1502,l.end);
        assertEquals("你好,今天",l.text);assertEquals("こんにちは",l.alt);
        assertEquals("甲",s.people.get(l.role).name);
    }
    @Test public void unsupportedOrDamaged()throws Exception{
        assertNull(read(fixture("S_HDMV/PGS","ignored")));
        assertNull(read(new byte[2]));
        assertThrows(IOException.class,()->read(new byte[72]));
        assertThrows(IOException.class,()->read(fixture("S_TEXT/SSA","bad")));
        assertEquals("测试",read(fixture("S_TEXT/UTF8","测试")).lines.get(0).text);
    }
    @Test public void localContainerIfSupplied()throws Exception{
        String path=System.getenv("MANYING_TEST_MKV");
        if(path==null) {
            assertNull(read(fixture("A_FLAC","not text")));return;
        }
        try(FileInputStream in=new FileInputStream(path)){
            Script s=MatroskaText.read(in.getChannel());
            assertNotNull(s);assertEquals(10,s.size());assertEquals(3,s.people.size());
            assertEquals(200,s.lines.get(0).start);assertEquals(29800,s.end());
            assertEquals("米粒",s.people.get(s.lines.get(0).role).name);
        }
    }
}
