package com.example.mir2tester;

import android.app.Activity;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import androidx.documentfile.provider.DocumentFile;
import java.io.File;

/** Dedicated native game viewport. Uses the fixed local client resource root. */
public final class Mir2GameActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (android.os.Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            finish();
            return;
        }
        File dir = new File("/storage/emulated/0/mir2");
        if (!dir.isDirectory()) { finish(); return; }
        applyImmersiveMode();
        DocumentFile root = DocumentFile.fromFile(dir);
        int sex=getIntent().getIntExtra("mir2.character.sex",0);
        int hair=getIntent().getIntExtra("mir2.character.hair",0);
        int spawnX=getIntent().getIntExtra("mir2.player.x",350);
        int spawnY=getIntent().getIntExtra("mir2.player.y",350);
        setContentView(new Mir2GameView(this,root,this::finish,sex,hair,spawnX,spawnY,Mir2Connection.activeSession));
    }
    private void applyImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyImmersiveMode();
    }

}
