// Original silent short for offline playback tests. Render it with @napi-rs/canvas and FFmpeg.
// Usage: node tools/studio.cjs <new-directory> <path-to-ffmpeg>
const fs = require("node:fs"), path = require("node:path");
const {spawn} = require("node:child_process");
const {once} = require("node:events");
const {createCanvas, Path2D} = require("@napi-rs/canvas");
const [dest,ffmpeg]=process.argv.slice(2);
if (!dest || !ffmpeg || fs.existsSync(dest)) throw Error("Pass an unused directory and an FFmpeg path.");
fs.mkdirSync(dest,{recursive:true});
const W=960,H=540, fps=18, seconds=30;
const picture=createCanvas(W,H), scenery=[createCanvas(W,H),createCanvas(W,H)];
let g;
const line="#352d48";
function rect(x,y,w,h,color){g.fillStyle=color;g.fillRect(x,y,w,h)}
function circle(x,y,r,fill,outline,thickness=3,ry=r){
  g.beginPath(); g.ellipse(x,y,r,ry,0,0,Math.PI*2); paint(fill,outline,thickness);
}
function paint(fill,edge,n){
  if(fill){g.fillStyle=fill;g.fill()}
  if(edge){g.lineWidth=n;g.strokeStyle=edge;g.stroke()}
}
function p(data,fill,edge,n=3){
  const path=new Path2D(data);
  if(fill){g.fillStyle=fill;g.fill(path)}
  if(edge){g.lineWidth=n;g.strokeStyle=edge;g.stroke(path)}
}
function grad(y,y2,...cols){
  const v=g.createLinearGradient(0,y,0,y2);
  cols.forEach((c,i)=>v.addColorStop(i/(cols.length-1),c));return v;
}
function set(x,y,scale=1){g.save(); g.translate(x,y);g.scale(scale,scale);}
function mirror(f){for(let i of [-1,1]){g.save();g.scale(i,1);f(i);g.restore()}}
function star(x,y,r,c){
  set(x,y,r/10);p("M0-13 Q1-1 9 0 Q1 1 0 13 Q-1 1 -9 0 Q-1 -1 0-13Z",c);g.restore();
}
function rng(v){return ()=> (v=(Math.imul(v,1664525)+1013904223)>>>0)/4294967296}
function background(night){
  const rand=rng(40329);
  g.lineJoin=g.lineCap='round';
  rect(0,0,W,H,night?grad(0,360,"#364373","#7969ac","#dea2b5","#ffc28b"):grad(0,340,"#7163a2","#be94bd","#ffb497","#ffe1a1"));
  const sunX=night?584:398,sunY=night?162:255;
  for(let i=11;i>0;i--)circle(sunX,sunY,41+12*i,"#ffdfa00b");
  circle(sunX,sunY,night?28:61,night?"#fff0be":"#fff0b9");
  if(night)circle(sunX-11,sunY-8,24,"#a67cb2");
  for(let i=0;i<80;i++){
    const x=rand()*W,y=rand()*190;
    if (i<11)star(x,y,2+rand()*3,"#ffefd2");else circle(x,y,rand()*1.6,"#fff3d4ab");
  }
  for(let i=0;i<17;i++){
    set(rand()*W,90+rand()*230,.5+rand()*1.5);
    g.scale(1,rand()*.5+.25);
    p('M-152 3 Q-92 -1 -79 -10 Q-58 -25 -37 -23 C-26 -39 -4 -38 17 -25 Q29 -29 51 -17 L111 -13 L40 -10 L163 -3Z',night?"#ffd5a93d":"#fff1c350");
    g.restore();
  }
  // distant coastline, lit windows, viaduct
  p("M0 289 L103 235 164 269 191 251 264 280 297 273 369 295 572 299 624 266 660 268 752 231 790 260 883 203 960 251 960 433 0 433Z","#926e93");
  for(let i=0;i<59;i++){
    const x=i*17-12,y=215+90*rand()+50*(1-Math.abs(465-x)/450),w=15+rand()*31;
    rect(x,y,w,370-y,i%2?"#696188":"#7d6690");rect(x+5,y-9,6,10,"#716086");
    for(let a=x+5;a<x+w-2;a+=8)for(let b=y+7;b<350;b+=10)if(rand()<.38)rect(a,b,4,5,"#ffcf94");
  }
  rect(0,335,960,92,grad(335,425,"#e79aa0","#73669a","#443f70"));
  for(let i=0;i<95;i++)rect(rand()*960,340+rand()*59,8+rand()*64,1+rand()*2,"#ffe3a784");
  for(let i=0;i<32;i++)rect(sunX-48+rand()*76,338+rand()*60,8+rand()*58,1+rand()*3,"#ffe5a9");
  p("M0 273 Q215 289 446 249 T960 220 M0 303 Q215 306 446 257 T960 230",null,"#584765",2);
  for(const x of [107,841]){
    rect(x,173,7,225,"#494160");rect(x-20,210,51,5,"#494160");rect(x-20,259,51,4,"#494160");
    for(const k of [-13,17])rect(x+k,201,4,10,"#494160");
  }
  for(let i=0;i<8;i++){
    set(423+i*22,217+Math.sin(i)*6,.42+rand()*.4);p("M-9 -5 Q-2 -5 0 0 Q2 -5 11 -7",null,"#614764",2);g.restore()
  }
  rect(0,420,960,120,grad(420,540,"#5c5070","#352e49"));
  for(let x=-300;x<1400;x+=104)p("M"+x+" 420 L"+(x+(x-480)*.32)+" 540",null,"#88718a",2);
  for(let y of [420,433,452,481,524])rect(0,y,960,2,"#342f4c");
  for(let x=10;x<W;x+=80)rect(x,318,6,108,"#51405a");
  rect(0,314,960,8,"#4d3f5d");rect(0,312,960,3,"#ffcb95");
  // Canopy and ticket counter frame
  for(const x of [37,891]){
    rect(x,0,32,443,"#38324d");rect(x+6,0,18,430,"#514363");rect(x+26,0,4,441,"#a57078");
    rect(x-9,397,50,46,"#292941");
  }
  p("M0 0H960V22H890L812 89H790L855 22H102L168 89H144L65 22H0Z","#302943");
  for(let x of [47,848]){
    rect(x,46,70,62,"#392e47");rect(x+5,51,60,52,"#ffe6b5");
    if (x<80) {
      g.fillStyle="#473653";g.font="bold 34px Bahnschrift, sans-serif";g.textAlign="center";g.fillText("16",x+35,89)
    } else {
      set(x+35,77);p("M-16 0H15 M3 -11 L15 0 3 11",null,"#473653",5);g.restore();
    }
  }
  for(let x of [180,726]){
    rect(x,391,21,117,"#2e293d");rect(x-12,496,46,12,"#221e36");
  }
  for(const y of [356,390]){
    rect(139,y,680,29,"#392b42");rect(144,y+3,670,20,grad(y,y+23,"#aa6760","#955557"));
    rect(145,y+2,668,4,"#e6a273");
    for(const x of [161,791])circle(x,y+12,3,"#4a3652");
  }
  p("M145 425H812L847 457H109Z","#c78369",line,4);
  rect(109,456,738,19,"#553953");rect(110,456,735,5,"#f2ad72");
  // A few decorative foreground leaves
  for(let side of [0,1]){
    set(side*960,536);if(side)g.scale(-1,1);
    for(let i=0;i<13;i++){
      set(rand()*120,10,.6+rand()*.65);g.rotate(-.45+rand()*.95);
      p("M0 0 Q-32 -65 -12 -95 Q10 -70 0 0Z",i%2?"#312a47":"#484064");
      p("M0 0 L-11 -79",null,"#746286",1.3);g.restore()
    }g.restore()
  }
}
function lamp(t){
  set(480,67);
  rect(-3,-62,6,48,line);
  let flash=t>17 && t<21;
  for(let i=9;i>0;i--)circle(0,15,19+i*6,flash?"#fff6b917":"#ffc86d0e");
  circle(0,12,20,flash?"#fffbdc":"#ffdc87",line,3,26);
  circle(-7,15,5,"#fffbe0",null,1,11);
  p('M-29 3L-12 -14L-8 -22H8L12 -14L29 3Z',"#584461",line,4);
  rect(-8,36,16,4,line);
  g.restore();
}

function cat(isDark,x,y,s,face,t,speak,blink){
  const fur=isDark?"#464460":"#ffe8c3",ear=isDark?"#c07f8b":"#f6a181",shade=isDark?"#33314e":"#eeb487",cream="#fff5db";
  const scarf=isDark?"#f3b34f":"#dd6153",wrap=isDark?"#b96945":"#a73c54";
  set(x,y,s);g.scale(face,1);
  let sway=Math.sin(t*2.4)*.035;
  g.save();g.translate(-50,98);g.rotate(sway*3.4);
  p("M17 19 C-32 44 -116 28 -102 -45 Q-97 -65 -77 -53 C-62 -43 -99 6 10 -8Z",fur,line,5);
  p("M-102 -30 Q-91 -23 -77 -28 M-99 -13 Q-90 -7 -77 -13",null,isDark?"#88829a":"#e69c65",7);
  g.restore();
  // Paws, belly and striped scarf
  p("M-46 23 Q-79 55 -67 106 Q-48 135 33 121 Q72 119 59 81 Q60 38 35 24Z",fur,line,5);
  circle(1,91,43,cream,null,0,31);
  mirror(i=>{
    circle(-33,121,25,cream,line,4,12);
    p("M-31 123 L-31 130 M-39 121 L-40 129",null,shade,2);
  });
  p("M-55 34 Q-60 64 -94 87 L-55 102 Q-30 79 -25 53Z",wrap,line,4);
  p("M-79 75L-51 87M-72 68L-46 80",null,scarf,4);
  p("M-62 35 Q-72 57 -57 65 Q-8 82 50 58 Q56 50 47 33Z",scarf,line,4);
  p("M-59 55 Q-30 69 31 56",null,wrap,3);
  circle(15,65,13,"#ffe792",line,3);circle(13,71,3,line);rect(0,64,27,2,wrap);
  // The face is animated independently from the tail and torso.
  g.save();
  g.translate(0,sway*62);
  g.rotate(sway+(isDark ? .018 : -.04));
  p("M-80 -25 Q-87 -79 -77 -99 Q-69 -111 -33 -72 Q0 -81 37 -68 Q69 -104 78 -91 Q85 -70 78 -23 C107 47 46 60 -9 57 C-80 56 -103 24 -80 -25Z",fur,line,5);
  p("M-74 -46 L-70 -87Q-53 -76 -47 -64Z M48 -61Q65 -80 70 -80L70 -41Z",ear);
  p("M-86 -7 Q-73 6 -63 9 L-70 10 Q-47 54 27 54C-31 68 -94 43 -86 -7",shade);
  if(isDark){
    p("M-64 18 Q-35 20 -11 -6 Q11 -41 33 -8 Q58 10 78 7 Q70 53 3 54 Q-56 52 -64 18Z",cream);
    p("M-46 -56Q-19 -74 11 -64",null,"#76708c",5)
  }else{
    p("M-28 -69 Q-22 -43 -15 -50 L-13 -74 M-3 -73 Q1 -36 11 -52 L15 -73 M26 -69 Q22 -49 31 -51 L40 -65","#df8c57");
    p("M-80 -12 L-59 -8 L-83 -1 M-83 3 L-63 9 L-78 14 M79 -12 L63 -6 L85 -2","#e4985d");
    circle(11,22,45,cream,null,0,23);
  }
  for(let cx of [-26,46]){
    circle(cx,14,14,isDark?"#da8790":"#f6a17f",null,0,6.5);
    let eye=isDark?"#f7c278":line;
    if(blink) p("M"+(cx-10)+" -3q10 10 20 0",null,eye,4);
    else {
      circle(cx,-7,10,eye,line,2,14);
      if(isDark)circle(cx+2,-6,5,line,null,0,11);
      circle(cx+4,-12,3.8,"#fff9ed")
    }
  }
  if(speak)circle(12,22,8,"#b24d59",line,2.6,4+Math.abs(Math.sin(t*15))*7);
  p("M-5 15 Q2 23 12 13 Q20 22 27 14 M12 11V15",null,line,3.5);
  p("M5 6Q12 3 19 6L12 12Z","#c56459",line,2);
  mirror(()=>p("M-69 7L-101 1M-69 15L-99 21",null,line,2.6));
  p("M-76 -18 Q-79 -5 -78 -1",null,"#ffffff8c",3);
  g.restore();
  g.restore()
}

const lines=[
  [200,3210,0,"末班车要开去哪儿？","Where does the last train go?"],
  [3460,6420,1,"去一个有海的地方。","Somewhere by the sea."],
  [6850,9800,0,"可我没见过海。","But I've never seen the sea."],
  [8970,11100,1,"我也没见过。","Neither have I."],
  [11500,14500,0,"那你怎么知道方向？","How will you find your way?"],
  [14700,17760,1,"听，风里有浪声。","Listen. The waves are in the wind."],
  [18010,20800,2,"开往星海的列车即将进站。","The train to Star Bay is arriving."],
  [21100,24200,1,"这次可别坐过站啦。","Let's not miss our stop this time."],
  [24400,27100,0,"那我要靠窗的座位！","Then I get the window seat!"],
  [27300,29800,1,"好，海归你看。","All right. The view is yours."]
];
const cut=t=>t<11.4?0:t<22.6?1:2;
function position(role,t){
  const shot=cut(t);
  const x=(shot===0?0:shot===1?-30:25) + (shot===1?1-role:role)*398+281+Math.sin(t*.78)*14;
  return [x,shot===1?325:334,shot===1 ? .9 : .84];
}
const project={
  manying:1, people:['米粒','阿墨','车站广播'].map((name,i)=>({id:'p'+i,name,color:[1,0,5][i],shape:i===2?3:0})),
  lines:lines.map(([start,end,who,text,alt])=>{
    let keys=[],avoid=[];
    for(const t of [start,...[11400,22600].filter(n=>n>start && n<end)]){
      const until=Math.min(...[end,...[11400,22600].filter(n=>n>t)]);
      for(let i=0;i<2;i++){
        let [x,y,sc]=position(i,t/1000);
        avoid.push([t-start,until-start,+((x-111*sc-20)/W).toFixed(3),+((y-112*sc)/H).toFixed(3),
          +((x+111*sc+20)/W).toFixed(3),+((y+65*sc)/H).toFixed(3)])
      }
      if(who===2)continue;
      for(let at=t;at<until;at+=380){
        const [x,y,sc]=position(who,at/1000);
        keys.push([at-start,+((x+(x>480?-10:10))/W).toFixed(4),+((y+10)/H).toFixed(4),.146,at===t]);
      }
    }
    return {start,end,role:'p'+who,text,alt,keys,avoid,top:who===2};
  })
};
fs.writeFileSync(path.join(dest,"demo.manying.json"),JSON.stringify(project));
for(let i of [0,1]) {g=scenery[i].getContext("2d");background(i===1)}
function frame(t){
  const night=cut(t)===1;
  g=picture.getContext("2d");g.lineJoin=g.lineCap="round";
  g.drawImage(scenery[Number(night)],0,0);
  lamp(t);
  for(let i=0;i<2;i++){
    const [x,y,sc]=position(i,t);
    const active=lines.some(([s,e,who])=>who===i&&s<=t*1000&&e>t*1000);
    circle(x,y+sc*121,75,"#492a4455",null,0,10);
    cat(i===1,x,y,sc,x>480?-1:1,t+i*2,active,((t+i*1.4)%3.73)<.15);
  }
  const rand=rng(1271);
  for(let i=0;i<16;i++){
    let x=rand()*W,y=rand()*H;
    circle(x+Math.sin(t*.9+i)*18,y+Math.cos(t*.5+i)*8,1+rand()*1.3,"#fffacf99");
  }
}
function encode(n){
  return new Promise((resolve,reject)=>{
    n.on("error",reject);n.on("close",code=>code===0?resolve():reject(Error("encode failed "+code)))
  })
}
(async()=>{
  const processVideo=spawn(ffmpeg,["-nostdin","-hide_banner","-loglevel","error","-f","rawvideo","-pix_fmt","rgba",
    "-s",W+"x"+H,"-r",String(fps),"-i","pipe:0","-an","-pix_fmt","yuv420p","-c:v","libx264","-threads","3",
    "-vf","scale=800:450:flags=lanczos","-preset","slow","-tune","animation","-crf","27","-g","54","-movflags","+faststart",path.join(dest,"demo.mp4")],
    {windowsHide:true,stdio:["pipe","ignore","inherit"]});
  const finished=encode(processVideo);
  frame(2.5);
  fs.writeFileSync(path.join(dest,"cover.webp"),picture.toBuffer("image/webp",87));
  for(let i=0;i<fps*seconds;i++){
    frame(i/fps);
    if(!processVideo.stdin.write(Buffer.from(picture.data())))await once(processVideo.stdin,'drain');
  }
  processVideo.stdin.end();
  await finished;
  console.log("Rendered",seconds,"seconds",fps*seconds,"frames",project.lines.length,"lines")
})().catch(e=>{console.error(e.message);process.exitCode=1});
