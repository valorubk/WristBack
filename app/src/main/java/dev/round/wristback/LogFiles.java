package dev.round.wristback;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;

/** Called exclusively by the serial I/O worker. A record and its annotation move together. */
final class LogFiles {
    static final long LIMIT=2L*1024*1024;
    static final int KEEP=120;
    private final File dir;
    LogFiles(File dir){this.dir=dir;}
    private void prepare() throws IOException {
        if(!dir.isDirectory() && !dir.mkdirs())throw new IOException("log folder unavailable");
    }
    static final class Item {
        final String id,mode,action,reason,outcome,label,destination;
        final long time;
        final MotionDetector.Profile profile;
        final int level,samples,turns,shakes;
        Item(String id,String line) {
            String[] cells=line.split(",",-1);
            if(cells.length!=17 && cells.length!=18)throw new IllegalArgumentException("incomplete header");
            profile=cells.length==18?MotionDetector.Profile.valueOf(cells[16]):MotionDetector.Profile.CLASSIC;
            this.id=id;time=Long.parseLong(cells[0]);mode=cells[2];level=Integer.parseInt(cells[3]);
            // Before 1.3 the gesture code was the fixed destination.
            action=gestureCode(cells[5]);reason=cells[7];samples=Integer.parseInt(cells[8]);
            destination=mode.equals("GLOBAL")?("1.1".equals(cells[1])||"1.2".equals(cells[1])?cells[5]:cells[6]):"PREVIEW";
            turns=Integer.parseInt(cells[11]);shakes=Integer.parseInt(cells[12]);
            outcome=cells[15];label=gestureCode(cells[cells.length-1]);
        }
    }
    static String gestureCode(String code) {
        return switch(code){case "BACK" -> "TURN";case "HOME" -> "SHAKE";default -> code;};
    }
    private File[] list(){
        File[] fs=dir.listFiles((d,n)->n.matches("[0-9]+_[0-9]+[.]csv"));
        if(fs==null)return new File[0];
        Arrays.sort(fs,Comparator.comparing(File::getName).reversed());
        return fs;
    }
    private void atomic(File f,byte[] bytes) throws IOException {
        File tmp=new File(dir,"writing.tmp");
        Files.write(tmp.toPath(),bytes);
        Files.move(tmp.toPath(),f.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
    void save(GestureTrace.Snapshot s,String outcome) throws IOException {
        prepare();
        atomic(new File(dir,s.id),s.encode(outcome).getBytes(StandardCharsets.UTF_8));
        trim();
    }
    private void trim() throws IOException {
        File[] files=list();
        long total=0;
        for(File f:files)total+=f.length();
        int left=files.length;
        for(int pass=0;pass<3 && (total>LIMIT||left>KEEP);pass++){
            for(int i=files.length-1;i>=0 && (total>LIMIT||left>KEEP);i--){
                File f=files[i];
                if(f==null)continue;
                if(pass<2){
                    Item item=read(f);
                    if(item!=null && (!"UNRATED".equals(item.label) ||
                            (pass==0&&!"NONE".equals(item.action)))) continue;
                }
                total-=f.length();Files.delete(f.toPath());files[i]=null;left--;
            }
        }
    }
    private Item read(File f) throws IOException {
        try(BufferedReader r=Files.newBufferedReader(f.toPath(),StandardCharsets.UTF_8)){
            String row=r.readLine();
            return row==null ? null : new Item(f.getName(),row);
        } catch(IllegalArgumentException ex){ return null; }
    }
    List<Item> items() throws IOException {
        ArrayList<Item> items=new ArrayList<>();
        for(File f:list()){
            Item i=read(f);
            if(i!=null)items.add(i);
        }
        return items;
    }
    void label(String id,String value) throws IOException {
        if(!id.matches("[0-9]+_[0-9]+[.]csv")||!value.matches("RIGHT|FALSE|BACK|HOME|TURN|SHAKE|DOUBLE_SHAKE|FAILED|UNRATED"))
            throw new IllegalArgumentException("bad label");
        File f=new File(dir,id);
        String body=new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);
        int eol=body.indexOf('\n');
        if(eol<0||body.lastIndexOf(',',eol)<0)throw new IOException("corrupt header");
        String updated=body.substring(0,body.lastIndexOf(',',eol)+1)+value+body.substring(eol);
        atomic(f,updated.getBytes(StandardCharsets.UTF_8));trim();
    }
    void state(String line) throws IOException {
        prepare();
        File current=new File(dir,"states.csv");
        if(current.length()>=32768)Files.move(current.toPath(),new File(dir,"previous.csv").toPath(),StandardCopyOption.REPLACE_EXISTING);
        try(FileOutputStream f=new FileOutputStream(current,true)){
            f.write((line+"\n").getBytes(StandardCharsets.US_ASCII));
        }
    }
    void clear() throws IOException {
        for(File f:list())Files.deleteIfExists(f.toPath());
        for(String n:new String[]{"states.csv","previous.csv","writing.tmp"})
            Files.deleteIfExists(new File(dir,n).toPath());
    }
}
