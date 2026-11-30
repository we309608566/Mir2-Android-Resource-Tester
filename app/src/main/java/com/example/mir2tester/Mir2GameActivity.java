package com.example.mir2tester;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.content.Intent;
import android.net.Uri;
import androidx.documentfile.provider.DocumentFile;

/** Dedicated native game viewport activity. */
public final class Mir2GameActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        Uri uri=getIntent().getData();
        if(uri==null){finish();return;}
        DocumentFile root=DocumentFile.fromTreeUri(this,uri);
        setContentView(new Mir2GameView(this,root,this::finish));
    }
}