package in.spulberdrive.game;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/** Shows the game (assets/index.html) full screen and can host nearby races. */
public class MainActivity extends Activity {
    private WebView web;
    private RelayServer relay;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        web.setBackgroundColor(0xFF07474B);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        web.setWebViewClient(new WebViewClient() {
            // The game is one local page: never leave it.
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        web.addJavascriptInterface(new Bridge(), "TTApp");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    public class Bridge {

        /** Starts the race host on this phone and returns its address, or "" if it cannot. */
        @JavascriptInterface public String host() {
            synchronized (MainActivity.this) {
                try {
                    if (relay == null) { RelayServer r = new RelayServer(8765); r.start(); relay = r; }
                    return RelayServer.localAddress();
                } catch (Exception e) { return ""; }
            }
        }
    }

    @SuppressWarnings("deprecation")
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) web.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        web.evaluateJavascript("window.ttBack?ttBack():false", v -> { if (!"true".equals(v)) finish(); });
    }

    @Override protected void onPause() { super.onPause(); web.onPause(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); }
    @Override protected void onDestroy() {
        if (relay != null) relay.close();
        web.destroy();
        super.onDestroy();
    }
}
