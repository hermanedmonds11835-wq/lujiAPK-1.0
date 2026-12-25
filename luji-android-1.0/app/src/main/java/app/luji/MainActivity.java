package app.luji;

import android.app.Activity;
import android.content.*;
import android.net.*;
import android.app.AlertDialog;
import android.os.Environment;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.*;
import android.widget.Toast;
import java.io.*;

public class MainActivity extends Activity {
  private ValueCallback<Uri[]> files;

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    WebView w = new WebView(this);
    w.setFitsSystemWindows(true);
    w.getSettings().setJavaScriptEnabled(true);
    w.getSettings().setDomStorageEnabled(true);
    w.getSettings().setMediaPlaybackRequiresUserGesture(false);
    w.addJavascriptInterface(this, "Android");
    w.setWebChromeClient(new WebChromeClient() {
      @Override public void onGeolocationPermissionsShowPrompt(String o, GeolocationPermissions.Callback c) {
        c.invoke(o, true, false);
      }
      @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
        if (files != null) files.onReceiveValue(null);
        files = cb;
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"video/*", "image/*"})
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, 1);
        return true;
      }
    });
    setContentView(w);
    web = w;
    w.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
        Uri u = req.getUrl();
        if ("192.168.169.1".equals(u.getHost())) camera(u);
        else try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) { toast("没有可打开的应用"); }
        return true;
      }
    });
    // 记录仪 WiFi 没有外网，需要指定走 WiFi
    ConnectivityManager cm = getSystemService(ConnectivityManager.class);
    cm.requestNetwork(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), new ConnectivityManager.NetworkCallback() {
      @Override public void onAvailable(Network n) { wifi = n; }
      @Override public void onLost(Network n) { wifi = null; }
    });
    requestPermissions(new String[]{"android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_COARSE_LOCATION"}, 2);
    try (InputStream in = getAssets().open("index.html")) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buf = new byte[8192];
      for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
      w.loadDataWithBaseURL("https://luji.local/", out.toString("UTF-8"), "text/html", "UTF-8", null);
    } catch (IOException e) { throw new RuntimeException(e); }
  }

  private WebView web;
  private volatile Network wifi;

  private void toast(String m) { runOnUiThread(() -> Toast.makeText(this, m, Toast.LENGTH_SHORT).show()); }

  private void camera(Uri u) {
    boolean file = u.getPath() != null && !u.getPath().startsWith("/app/");
    if (file) toast("开始下载，请勿离开");
    new Thread(() -> {
      Uri saved = null;
      try {
        java.net.URL url = new java.net.URL(u.toString());
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) (wifi != null ? wifi.openConnection(url) : url.openConnection());
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        try (InputStream in = c.getInputStream()) {
          OutputStream out;
          if (file) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, u.getLastPathSegment());
            v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            saved = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            out = getContentResolver().openOutputStream(saved);
          } else out = new ByteArrayOutputStream();
          try (OutputStream o = out) {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
          }
          if (file) toast("已保存到“下载”文件夹");
          else {
            String text = ((ByteArrayOutputStream) out).toString("UTF-8");
            runOnUiThread(() -> {
              if (u.getPath().endsWith("getfilelist"))
                web.evaluateJavascript("document.getElementById('js').value=" + org.json.JSONObject.quote(text) + ";document.getElementById('parse').click()", null);
              else new AlertDialog.Builder(this).setTitle("记录仪返回").setMessage(text).setPositiveButton("好", null).show();
            });
          }
        }
      } catch (Exception e) {
        if (saved != null) getContentResolver().delete(saved, null, null);
        toast("连接记录仪失败：" + e.getMessage());
      }
    }).start();
  }

  @Override protected void onActivityResult(int req, int res, Intent d) {
    if (req != 1 || files == null) return;
    Uri[] r = null;
    if (res == RESULT_OK && d != null) {
      ClipData c = d.getClipData();
      if (c != null) {
        r = new Uri[c.getItemCount()];
        for (int i = 0; i < r.length; i++) r[i] = c.getItemAt(i).getUri();
      } else if (d.getData() != null) r = new Uri[]{d.getData()};
    }
    files.onReceiveValue(r);
    files = null;
  }

  @JavascriptInterface public void save(String dataUrl) {
    ContentValues v = new ContentValues();
    v.put(MediaStore.Images.Media.DISPLAY_NAME, "luji_" + System.currentTimeMillis() + ".jpg");
    v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
    Uri u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
    String msg = "已保存到相册";
    try (OutputStream o = getContentResolver().openOutputStream(u)) {
      o.write(Base64.decode(dataUrl.substring(dataUrl.indexOf(',') + 1), Base64.DEFAULT));
    } catch (Exception e) { msg = "保存失败"; }
    String m = msg;
    runOnUiThread(() -> Toast.makeText(this, m, Toast.LENGTH_SHORT).show());
  }
}
