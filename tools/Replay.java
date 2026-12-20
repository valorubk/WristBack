package dev.round.wristback;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Same recognizer as the APK. A partial pre-roll can lack a previous cooldown.
 * Reject baseline mismatches instead of treating them as training evidence. */
public final class Replay {
    private static final String[] levels={"稳健","标准","灵敏"};
    static String gesture(String v){
        return switch(v){case "BACK" -> "TURN";case "HOME" -> "SHAKE";default -> v;};
    }
    static final class Group {
        int total, marked, failed, mismatch, eligible;
        final int[] hit=new int[3],extra=new int[3],miss=new int[3],wrong=new int[3];
        void analyze(Path f) throws IOException {
            List<String> rows=Files.readAllLines(f);
            String[] m=rows.get(0).split(",");
            int level=Integer.parseInt(m[3]), sign=Integer.parseInt(m[4]);
            String actual=gesture(m[5]),mark=gesture(m[m.length-1]),outcome=m[15];
            boolean old=m[1].equals("1.1")||m[1].equals("1.2");
            var profile=m.length==18?MotionDetector.Profile.valueOf(m[16]):MotionDetector.Profile.CLASSIC;
            String binding=m[2].equals("GLOBAL")&&!actual.equals("NONE")?(old?m[5]:m[6]):"-";
            LegacyDetector legacy=new LegacyDetector(level,sign);
            String legacyResult="NONE";
            total++;
            if(!"UNRATED".equals(mark))marked++;
            if("FAILED".equals(mark))failed++;
            String[] predicted=new String[3];
            for(int l=0;l<3;l++){
                MotionDetector d=new MotionDetector(l,sign,profile);
                String answer="NONE";
                int n=0;
                for(int j=1;j<rows.size();j++){
                    String[] p=rows.get(j).split(",");
                    int dt=Integer.parseInt(p[0]);
                    long t=100000L+dt;
                    float x=Float.parseFloat(p[2]), y=Float.parseFloat(p[3]), z=Float.parseFloat(p[4]);
                    var action=p[1].equals("G")?d.gyro(t,x,y,z):d.accel(t,x,y,z);
                    if(action!=MotionDetector.Gesture.NONE){answer=action.name();n++;}
                    if(old&&l==level){
                        var a=p[1].equals("G")?legacy.gyro(t,x,y,z):legacy.accel(t,x,y,z);
                        if(a!=LegacyDetector.Action.NONE) legacyResult=legacyResult.equals("NONE")?gesture(a.name()):"MULTIPLE";
                    }
                }
                predicted[l]=n>1?"MULTIPLE":answer;
            }
            boolean reproduced=(old?legacyResult:predicted[level]).equals(actual);
            if(!reproduced)mismatch++;
            String expected=switch(mark){
                case "RIGHT" -> actual;
                case "TURN","SHAKE","DOUBLE_SHAKE" -> mark;
                case "FALSE" -> "NONE";
                default -> null;
            };
            boolean usable=!old&&reproduced&&expected!=null&&
                    !(profile==MotionDetector.Profile.SINGLE && "DOUBLE_SHAKE".equals(expected)) &&
                    Set.of("PREVIEW","OTHER_GESTURE","ACCEPTED","NO_MATCH").contains(outcome)
                    &&!m[7].equals("COOLDOWN");
            if(usable){
                eligible++;
                for(int i=0;i<3;i++){
                    String result=predicted[i];
                    if(expected.equals(result))hit[i]++;
                    else if("NONE".equals(expected)||"MULTIPLE".equals(result))extra[i]++;
                    else if("NONE".equals(result))miss[i]++;
                    else wrong[i]++;
                }
            }
            System.out.printf("%s %s %s %s %s %s %s %s %s %s%n",m[0],m[1],m[2]+"/"+profile,actual,binding,outcome,mark,
                    reproduced?"复现":"未复现",usable?"纳入":"仅查看",String.join("/",predicted));
        }
        void print(String title){
            System.out.printf("%s  共 %d，已评价 %d，原结果未复现 %d，动作对但未返回 %d，纳入对照 %d%n",
                    title,total,marked,mismatch,failed,eligible);
            if(eligible==0)return;
            for(int i=0;i<3;i++) System.out.printf("  %s  符合 %d，额外触发 %d，漏识别 %d，动作不符 %d%n",
                    levels[i],hit[i],extra[i],miss[i],wrong[i]);
        }
    }
    public static void main(String[] args) throws Exception {
        File[] files=new File(args[0]).listFiles((dir,n)->n.matches("[0-9]+_[0-9]+[.]csv"));
        if(files==null)throw new IOException("日志目录不可用");
        Arrays.sort(files);
        Map<String,Group> groups=new LinkedHashMap<>();
        if(files.length>0)System.out.println("时间戳 版本 场景/识别方式 手势 绑定 处理 反馈 原结果 对照 稳健/标准/灵敏");
        for(File file:files) {
            try(BufferedReader in=Files.newBufferedReader(file.toPath())){
                String[] h=in.readLine().split(",");
                if(h.length<2 || !Set.of("1.1","1.2","1.3","1.4","1.5","1.6").contains(h[1]) ||
                        h.length!=(Set.of("1.4","1.5","1.6").contains(h[1])?18:17))throw new IOException("unsupported version");
                String name=(h[2].equals("GLOBAL")?"日常":"手势确认")+" / "+
                        (h.length==18?h[16]:h[1].equals("1.3")?"CLASSIC":"旧版");
                groups.computeIfAbsent(name,key->new Group()).analyze(file.toPath());
            }catch(RuntimeException|IOException ex){throw new IOException("无效记录 "+file.getName(),ex);}
        }
        groups.forEach((name,group)->group.print(name));
        System.out.println("仅比较 1.3 及以上已评价且可复现的片段，按识别方式分组。未标注动作和未保存片段不能推断为正确或漏识别。");
    }
}
