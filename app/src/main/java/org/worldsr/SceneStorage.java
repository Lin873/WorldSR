package org.worldsr;

import android.app.AlertDialog;
import android.util.AtomicFile;
import android.widget.Toast;
import java.io.*;
import java.util.concurrent.*;

/** One private scene. UI must explicitly authorize overwrite and deletion. */
final class SceneStorage {
    private final Main main;
    private final AtomicFile file;
    private static final ExecutorService io=Executors.newSingleThreadExecutor();
    private boolean busy;
    SceneStorage(Main activity){
        main=activity;
        file=new AtomicFile(new File(main.getNoBackupFilesDir(),"room.wsr"));
    }
    boolean exists(){return file.getBaseFile().isFile();}
    private void message(String text){
        Toast.makeText(main,text,Toast.LENGTH_SHORT).show();
    }
    private void work(Callable<Runnable> operation){
        if(busy){message("正在处理实景");return;}
        busy=true;
        io.execute(()->{
            try{
                Runnable result=operation.call();
                main.runOnUiThread(()->{
                    busy=false;
                    if(main.resumed&&!main.isDestroyed())result.run();
                });
            }catch(Exception e){
                main.runOnUiThread(()->{busy=false;message("实景读写失败");});
            }
        });
    }
    void save(){
        Snapshot scene=main.scene.capture();
        if(scene==null){message("等待定位和深度校准后再保存");return;}
        new AlertDialog.Builder(main).setTitle(exists()?"覆盖上一份实景？":"保存实景到本机？")
                .setMessage("保留当前三维表面与相机纹理，可能含有私人信息。仅保存在应用内，可随时删除。")
                .setNegativeButton("取消",null).setPositiveButton("保存",(dialog,id)->work(()->{
                    FileOutputStream out=file.startWrite();
                    try{scene.write(out);file.finishWrite(out);}
                    catch(Exception e){file.failWrite(out);throw e;}
                    return ()->message("实景已保存，可在设置中回看");
                })).show();
    }
    void open(){
        int session=main.switchSeq;
        work(()->{
            Snapshot scene;
            try(FileInputStream input=file.openRead()){scene=Snapshot.read(input);}
            return ()->{if(session==main.switchSeq)main.replay(scene);};
        });
    }
    void remove(){
        new AlertDialog.Builder(main).setTitle("删除已保存的实景？")
                .setNegativeButton("取消",null).setPositiveButton("删除",(dialog,id)->work(()->{
                    file.delete();
                    if(exists())throw new IOException();
                    return ()->{if(main.scene.reviewing())main.demo();message("已删除实景");};
                })).show();
    }
}
