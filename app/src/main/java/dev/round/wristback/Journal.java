package dev.round.wristback;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

final class Journal {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final Handler UI=new Handler(Looper.getMainLooper());
    private static volatile boolean error;
    private final LogFiles files;
    private final Options options;
    Journal(Context ctx) {
        files=new LogFiles(new File(ctx.getNoBackupFilesDir(),"gestures"));
        options=new Options(ctx);
    }
    boolean enabled(){return options.on(Options.LOGS);}
    interface Task { void run() throws IOException; }
    private void write(Task work,Runnable done){
        IO.execute(()->{
            try{work.run();error=false;}
            catch(IOException|RuntimeException ex){error=true;Log.w("WristBack","Unable to update local log");}
            if(done!=null)UI.post(done);
        });
    }
    void state(String event){
        if(!enabled())return;
        String row=System.currentTimeMillis()+","+BuildConfig.VERSION_NAME+","+event;
        write(()->files.state(row),null);
    }
    void save(GestureTrace.Snapshot snap,String result){
        if(snap!=null&&enabled())write(()->files.save(snap,result),null);
    }
    void confirm(String id) {
        if(id!=null&&enabled()) write(()->files.label(id,"RIGHT"),null);
    }
    void label(LogFiles.Item item,String label,Runnable done) {
        write(()->files.label(item.id,label),done);
    }
    void load(Consumer<List<LogFiles.Item>> callback){
        IO.execute(()->{
            try{
                List<LogFiles.Item> items=files.items();
                UI.post(()->callback.accept(items));
            }catch(IOException|RuntimeException ex){error=true;UI.post(()->callback.accept(null));}
        });
    }
    void clear(Runnable done){write(files::clear,done);}
    boolean failed(){return error;}
}
