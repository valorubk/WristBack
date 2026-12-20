package dev.round.wristback;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
public class LogFilesTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    private final MotionDetector detector=new MotionDetector(1,0);
    private GestureTrace.Snapshot record(long time, String action) {
        var trace=new GestureTrace("GLOBAL",1,0);
        trace.sample(10,true,4f,0,0,1,detector);
        return trace.capture(10,time,action,"NONE".equals(action)?"WINDOW":"BACK");
    }
    @Test public void oldLogsKeepTheOriginalFixedActionsAndFeedback() {
        for(String version : List.of("1.1","1.2")) {
            var turn=new LogFiles.Item("1_1.csv","1,"+version+",GLOBAL,1,0,BACK,MATCH,MATCH,7,0,0,1,0,0,0,ACCEPTED,HOME");
            assertEquals("TURN",turn.action);
            assertEquals("BACK",turn.destination);
            assertEquals("SHAKE",turn.label);
            var shake=new LogFiles.Item("1_2.csv","1,"+version+",GLOBAL,1,0,HOME,MATCH,MATCH,7,0,0,0,1,0,0,ACCEPTED,BACK");
            assertEquals("SHAKE",shake.action);
            assertEquals("HOME",shake.destination);
            assertEquals("TURN",shake.label);
        }
    }
    @Test public void eachRecordKeepsItsBindingAndPracticeDoesNotNavigate() throws Exception {
        var fs=new LogFiles(tmp.newFolder());
        long time=1700000000000L;
        for(String gesture:List.of("TURN","SHAKE")) {
            for(String dest:List.of("HOME","BACK","PREVIEW")) {
                boolean practice=dest.equals("PREVIEW");
                var t=new GestureTrace(practice?"VERIFY_"+gesture:"GLOBAL",1,0);
                t.sample(10,true,4f,0,0,1,detector);
                fs.save(t.capture(10,time++,gesture,dest),practice?"PREVIEW":"ACCEPTED");
            }
        }
        var items=fs.items();
        assertEquals(6,items.size());
        for(int i=0;i<items.size();i++){
            assertEquals(i<3?"SHAKE":"TURN",items.get(i).action);
            assertEquals(List.of("PREVIEW","BACK","HOME").get(i%3),items.get(i).destination);
        }
    }
    @Test public void distinctBindingsAndProfileSurviveAnnotation() throws Exception {
        var old=new LogFiles.Item("1_2.csv","1,1.3,GLOBAL,1,0,SHAKE,BACK,MATCH,7,0,0,0,1,0,0,ACCEPTED,RIGHT");
        assertEquals("BACK",old.destination);
        assertEquals(MotionDetector.Profile.CLASSIC,old.profile);
        var fs=new LogFiles(tmp.newFolder());
        var t=new GestureTrace("GLOBAL",1,0,MotionDetector.Profile.PAIR);
        t.sample(25,true,5,0,0,0,detector);
        fs.save(t.capture(25,5000,"SHAKE","BACK"),"ACCEPTED");
        fs.label(fs.items().get(0).id,"DOUBLE_SHAKE");
        var item=fs.items().get(0);
        assertEquals(MotionDetector.Profile.PAIR,item.profile);
        assertEquals("SHAKE",item.action);
        assertEquals("DOUBLE_SHAKE",item.label);
        assertEquals("BACK",item.destination);
    }
    @Test public void noIdleLogAndSafeUnmatchedCapture() {
        var trace=new GestureTrace("PRACTICE",1,0);
        for(int i=0;i<2000;i++) trace.sample(10*i,false,0,0,9.81f,5,detector);
        assertFalse(trace.due(19990));
        assertNull(trace.capture(19990,20000,"NONE","STOP"));
        trace.sample(20000,true,3,0,0,1,detector);
        assertFalse(trace.due(20549));assertTrue(trace.due(20550));
        var r=trace.capture(20550,30000,"NONE","WINDOW");
        assertNotNull(r);
        assertEquals(BuildConfig.VERSION_NAME,r.header.split(",")[1]);
        assertEquals("PRACTICE",r.header.split(",")[2]);
        assertTrue(r.dt.length<=GestureTrace.N);
        assertTrue(r.dt[0]>=-3500);
        assertEquals(-550,r.dt[r.dt.length-1]);
        assertNull(trace.capture(20550,31000,"NONE","STOP"));
    }
    @Test public void adjacentRecognitionIsNeverRateLimited() {
        var t=new GestureTrace("GLOBAL",1,0);
        t.sample(25,true,5,0,0,0,detector);
        assertNotNull(t.capture(25,5000,"TURN","HOME"));
        t.sample(50,true,5,0,0,0,detector);
        assertNull(t.capture(70,5050,"NONE","WINDOW"));
        assertNotNull(t.capture(90,5090,"SHAKE","BACK"));
    }
    @Test public void feedbackIsReversibleAndDoesntChangeSamples() throws Exception {
        File dir=tmp.newFolder();
        var fs=new LogFiles(dir);
        fs.save(record(1700000000000L,"SHAKE"),"ACCEPTED");
        var item=fs.items().get(0);
        assertEquals("ACCEPTED",item.outcome);
        assertEquals("UNRATED",item.label);
        var path=new File(dir,item.id).toPath();
        var original=Files.readAllLines(path);
        fs.label(item.id,"FALSE");
        assertEquals("FALSE",fs.items().get(0).label);
        assertEquals(original.get(1),Files.readAllLines(path).get(1));
        fs.label(item.id,"UNRATED");
        assertEquals(original,Files.readAllLines(path));
        assertThrows(IllegalArgumentException.class,()->fs.label("../states.csv","FALSE"));
    }
    @Test public void annotationsSurviveRotationAndClearRemovesAllFiles() throws Exception {
        File dir=tmp.newFolder();var fs=new LogFiles(dir);
        fs.save(record(1700000000000L,"NONE"),"NO_MATCH");
        fs.label(fs.items().get(0).id,"TURN");
        for(int i=1;i<135;i++)fs.save(record(1700000000000L+i,"NONE"),"NO_MATCH");
        assertEquals(LogFiles.KEEP,fs.items().size());
        assertEquals("TURN",fs.items().get(LogFiles.KEEP-1).label);
        for(int i=0;i<1200;i++)fs.state("1234567890000,1.1,START,GLOBAL,1,0,true,true");
        assertTrue(new File(dir,"previous.csv").isFile());
        fs.clear();
        assertEquals(0,Objects.requireNonNull(dir.list()).length);
    }
    @Test public void spaceBoundAndConcurrentReadsOfOldSnapshot() throws Exception {
        File dir=tmp.newFolder();
        var fs=new LogFiles(dir);
        var t=new GestureTrace("GLOBAL",1,0);
        for(int i=0;i<GestureTrace.N;i++)t.sample(i*4,true,1.4321235f,2.3333333f,4.8976543f,5,detector);
        var first=t.capture(3072,1700001111000L,"TURN","HOME");
        assertNotNull(first);
        for(int i=0;i<100;i++){
            t.sample(3072+i*4,true,12.334566f,22.432123f,2.876544f,2,detector);
            fs.save(t.capture(3072+i*4,1700001111000L+i,"TURN","HOME"),"ACCEPTED");
        }
        assertEquals(1.4321235f,first.x[0],0);
        assertTrue(Arrays.stream(Objects.requireNonNull(dir.listFiles())).mapToLong(File::length).sum()<=LogFiles.LIMIT);
        assertTrue(fs.items().size()<100);
    }
}
