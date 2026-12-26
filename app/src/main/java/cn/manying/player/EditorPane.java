package cn.manying.player;

import android.app.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.view.*;
import android.widget.*;

import java.util.*;

/** Edit a private copy until the user saves. A camera cut is a step, never a tween. */
final class EditorPane {
    final PlayerScreen p;
    final MainActivity a;
    final Ui u;
    final Script.Line original,draft;
    Script.Person chosen;
    final ArrayList<Script.Point> initial;
    long offset;
    final int index;
    private TextView state,who,clock,label,originalText;
    private LinearLayout colors,shapes;
    private SeekBar slider;
    private boolean newShot,changed;
    private CheckBox cut;
    private final Deque<ArrayList<Script.Point>> history=new ArrayDeque<>();

    EditorPane(PlayerScreen player,Script.Line line){
        p=player;a=p.a;u=p.u;original=line;draft=line.copy();
        index=p.script.lines.indexOf(original);
        initial=new ArrayList<>(draft.keys);
        long from=p.position()-p.script.delay-line.start;
        offset=(from>=0&&from<line.end-line.start)?from:Math.min(80,line.end-line.start-1);
        select(p.script.people.get(line.role));
    }
    void attach(){
        p.stage.setClickable(false);
        p.film.marker((x,y)->addPoint(clamp(x),clamp(y)));
    }
    private float clamp(float val){return Math.min(.998f,Math.max(.002f,val));}
    long at(){return draft.start+offset;}
    void jump(){p.seek(at()+p.script.delay);p.bubbles.time(at());refreshInfo();}
    private void select(Script.Person role){
        chosen=role==null?null:new Script.Person(role.id,role.name,role.color,role.shape);
        draft.role=role==null?"":role.id;
        p.bubbles.override=chosen;p.bubbles.reset();
    }
    private void ensureRole(){
        if(chosen==null){
            String name="角色 "+(p.script.people.size()+1);
            select(new Script.Person("",name,p.script.people.size()%8,0));
        }
    }
    private void record() {
        history.push(new ArrayList<>(draft.keys));if(history.size()>24)history.removeLast();
        changed=true;
    }
    private void addPoint(float x,float y){
        record();
        if(draft.keys.isEmpty()||draft.autoPoint){
            // One tap is useful even on a paused middle frame. Replace uncertain tracks first.
            draft.keys.clear();draft.put(new Script.Point(0,x,y,.112f,true));
        }else{
            long t=offset;
            for(Script.Point key:draft.keys)if(Math.abs(key.at-t)<85){t=key.at;break;}
            if(draft.keys.size()>=Script.MAX_KEYS){u.toast("定位点已满");return;}
            draft.put(new Script.Point(t,x,y,.112f,t==0||newShot));
        }
        draft.autoPoint=false;
        if(cut!=null)cut.setChecked(false);
        refreshInfo();p.bubbles.reset();
    }
    private void refreshInfo(){
        if(state==null)return;
        int n=draft.keys.size();
        String status=n==0?"无指向":draft.locate(at())==null?"此时画外":n+" 个定位点";
        if(draft.autoPoint)status="待确认 · "+status;
        state.setText(status);
        clock.setText(String.format(Locale.ROOT,"%.2f / %.2f 秒",offset/1000.,(draft.end-draft.start)/1000.));
        if(draft.keys.isEmpty())label.setText("轻点说话人的脸，可为整句设置位置。");
        else label.setText("拖动时间条再点画面可跟随人物。换镜前先勾选切镜。");
    }
    LinearLayout header(){
        LinearLayout bar=u.row();u.pad(bar,4,0,12,0);
        u.add(bar,u.action("close","取消编辑",Ui.INK,this::cancel),44,46);
        u.flex(bar,u.single("编辑台词  ·  "+Ui.clock(draft.start),16,Ui.INK,true),-2);
        u.add(bar,u.button("保存",Ui.PLUM,Ui.WHITE,this::save),64,36);return bar;
    }
    View content(){
        ScrollView scroll=new ScrollView(a);
        LinearLayout box=u.col();scroll.addView(box);
        u.pad(box,17,12,17,24);
        LinearLayout row=u.fill(box,u.row());
        state=u.flex(row,u.single("",13,Ui.PLUM,true),-2);
        clock=u.add(row,u.single("",12,Ui.SUB,true),-2,-2);
        slider=new SeekBar(a);slider.setMax((int)Math.max(1,draft.end-draft.start-1));
        slider.setProgress((int)offset);slider.setContentDescription("句内定位时间");u.add(box,slider,-1,36);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int v,boolean fromUser){
                if(!fromUser)return;offset=Math.min(v,draft.end-draft.start-1);jump();
            }
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){jump();}
        });
        label=u.fill(box,u.text("",12,Ui.SUB,false));
        LinearLayout positions=u.fill(box,u.row());
        cut=new CheckBox(a);cut.setText("切镜");cut.setTextSize(13);cut.setChecked(newShot);
        cut.setOnCheckedChangeListener((v,checked)->newShot=checked);u.add(positions,cut,-2,48);
        u.gap(positions);
        u.add(positions,u.button("此后画外",Ui.TINT,Ui.PLUM,()->{
            if(draft.keys.size()>=Script.MAX_KEYS){u.toast("定位点已满");return;}
            record();draft.autoPoint=false;
            draft.keys.removeIf(k->k.at>=offset);
            draft.put(Script.Point.off(offset));
            p.bubbles.reset();refreshInfo();
        }),-2,36);
        u.space(positions,6);
        u.add(positions,u.button("整句无尾",Ui.TINT,Ui.PLUM,()->{
            record();draft.keys.clear();draft.autoPoint=false;p.bubbles.reset();refreshInfo();
        }),-2,36);
        u.add(positions,u.action("restore","撤销上次定位",Ui.PLUM,()->{
            draft.keys.clear();
            draft.keys.addAll(history.isEmpty()?initial:history.pop());
            draft.autoPoint=draft.keys.equals(initial)&&original.autoPoint;
            p.bubbles.reset();refreshInfo();
        }),39,42);
        u.space(box,6);u.rule(box);
        LinearLayout textBox=u.add(box,u.row(),-1,-2);u.pad(textBox,3,7);
        originalText=u.flex(textBox,u.text(draft.text,15,Ui.INK,true),-2);
        originalText.setMaxLines(3);originalText.setEllipsize(TextUtils.TruncateAt.END);
        u.add(textBox,u.action("edit","改台词文字",Ui.PLUM,this::editWords),42,42);
        u.press(textBox,Color.TRANSPARENT,12,this::editWords);
        u.rule(box);
        LinearLayout cast=u.add(box,u.row(),-1,58);
        u.add(cast,u.text("说话人",14,Ui.INK,true),-2,-2);
        u.space(cast,12);
        who=u.flex(cast,u.button("",Ui.TINT,Ui.PLUM,this::choosePerson),38);
        u.space(cast,6);u.add(cast,u.action("plus","新建角色",Ui.PLUM,()->nameDialog(true)),38,42);
        u.add(cast,u.action("edit","角色改名",Ui.SUB,()->nameDialog(chosen==null)),38,42);
        colors=u.add(box,u.row(),-1,44);
        shapes=u.add(box,u.row(),-1,45);
        refreshRole();refreshInfo();
        u.space(box,6);
        if(original.estimated||original.autoPoint) {
            CheckBox confirm=new CheckBox(a);confirm.setText("已核对本句的角色和位置");confirm.setTextSize(14);
            confirm.setChecked(confirmed);confirm.setOnCheckedChangeListener((v,yes)->{confirmed=yes;changed=true;});
            u.add(box,confirm,-1,45);
        }
        u.fill(box,u.text("角色名称、颜色和造型会沿用到该角色的所有台词。位置只改这一句。",12,Ui.SUB,false));
        return scroll;
    }
    private void refreshRole(){
        who.setText(chosen==null?"选择角色":chosen.name+"  ▾");
        p.bubbles.override=chosen;p.bubbles.reset();
        colors.removeAllViews();shapes.removeAllViews();
        for(int i=0;i<Ui.TONES.length;i++){
            int k=i;
            FrameLayout slot=u.flex(colors,new FrameLayout(a),44);
            boolean on=chosen!=null&&chosen.color==i;
            View chip=on?u.icon("check",Ui.WHITE,17):new View(a);
            chip.setBackground(u.round(Ui.TONES[i],20));
            slot.addView(chip,new FrameLayout.LayoutParams(u.dp(on?32:26),u.dp(on?32:26),Gravity.CENTER));
            slot.setContentDescription(Ui.COLORS[i]);slot.setSelected(on);
            u.press(slot,Color.TRANSPARENT,22,()->{
                ensureRole();chosen.color=k;changed=true;refreshRole();
            });
        }
        for(int i=0;i<Ui.SHAPES.length;i++){
            final int j=i;boolean selected=chosen==null?i==0:chosen.shape==i;
            if(i>0)u.space(shapes,7);
            TextView t=u.button(Ui.SHAPES[i],selected?Ui.PLUM:Ui.TINT,selected?Ui.WHITE:Ui.SUB,()->{
                ensureRole();chosen.shape=j;changed=true;refreshRole();
            });
            t.setSelected(selected);u.pad(t,1,0);u.flex(shapes,t,38);
        }
    }
    private void choosePerson(){
        List<Script.Person> cast=new ArrayList<>(p.script.people.values());
        String[] names=new String[cast.size()+2];names[0]="不标角色";
        for(int i=0;i<cast.size();i++)names[i+1]=cast.get(i).name;
        names[names.length-1]="＋  新建角色";
        new AlertDialog.Builder(a).setTitle("这句是谁说的？").setItems(names,(d,i)->{
            if(i==names.length-1){nameDialog(true);return;}
            select(i==0?null:cast.get(i-1));
            changed=true;
            refreshRole();
        }).show();
    }

    private EditText input(LinearLayout box,String hint,String content,int max){
        EditText field=new EditText(a);
        field.setHint(hint);field.setTextSize(16);field.setTextColor(Ui.INK);
        field.setSingleLine(max<=48);field.setMaxLines(max<=48?1:4);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        field.setText(content);field.setSelection(content.length());u.fill(box,field);
        return field;
    }
    private void nameDialog(boolean create) {
        LinearLayout box=u.col();u.pad(box,18,8);
        EditText name=input(box,"角色名",create?"":chosen.name,48);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(create?"新建角色":"修改姓名").setView(box)
                .setNegativeButton("取消",null).setPositiveButton("确定",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String s=name.getText().toString().trim();
            if(s.isEmpty()){name.setError("请填写角色名");return;}
            for(Script.Person person:p.script.people.values()){
                if(person.name.equals(s)&&(create || !person.id.equals(chosen.id))){name.setError("已有同名角色");return;}
            }
            if(create)select(new Script.Person("",s,p.script.people.size()%8,0));
            else chosen.name=s;
            changed=true;
            refreshRole();dialog.dismiss();
        }));
        dialog.show();
    }
    private void editWords(){
        LinearLayout box=u.col();u.pad(box,18,5);
        EditText first=input(box,"主字幕",draft.text,Script.MAX_TEXT);
        EditText second=input(box,"第二行，选填",draft.alt,Script.MAX_TEXT);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("修改文字").setView(box)
                .setNegativeButton("取消",null).setPositiveButton("确定",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String say=first.getText().toString().trim();
            if(say.isEmpty()){first.setError("台词不能为空");return;}
            draft.text=say;draft.alt=second.getText().toString().trim();changed=true;
            originalText.setText(say);p.bubbles.reset();dialog.dismiss();
        }));
        dialog.show();
    }
    void cancel() {
        if(!changed){p.closeEditor();return;}
        new AlertDialog.Builder(a).setTitle("放弃本次编辑？")
                .setNegativeButton("继续编辑",null).setPositiveButton("放弃",(d,i)->p.closeEditor()).show();
    }
    private boolean confirmed;
    private void save(){
        Script data=p.script.fork();
        if(chosen!=null){
            if(chosen.id.isEmpty()){
                String id=data.ensurePerson(chosen.name);
                if(id.isEmpty()){u.toast("角色数量已达上限");return;}
                chosen=new Script.Person(id,chosen.name,chosen.color,chosen.shape);
            }
            data.people.put(chosen.id,chosen);
            draft.role=chosen.id;
        }else draft.role="";
        if(confirmed||!draft.role.equals(original.role))draft.estimated=false;
        if(confirmed)draft.autoPoint=false;
        data.lines.set(index,draft);
        p.saveEdited(data,()->{
            p.closeEditor();
            u.toast("已在本机保存");
        });
    }
}
