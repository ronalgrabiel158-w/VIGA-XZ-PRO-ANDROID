package bo.vigaxz.pro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.print.PrintManager;
import android.util.Base64;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;
import org.json.JSONObject;
import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** V54 in an isolated, offline WebView; exports use Android's document picker. */
public class MainActivity extends Activity {
    private static final String PAGE = "https://appassets.androidplatform.net/assets/index.html";
    private static final int CREATE_FILE = 43;
    private static final int MAX_ENCODED = 90_000_000;
    private WebView web;
    private File pendingFile;
    private final AtomicBoolean exporting = new AtomicBoolean(false);

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(6,21,38));
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                Insets ime = insets.getInsets(WindowInsets.Type.ime());
                v.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));
                return WindowInsets.CONSUMED;
            });
        }
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(6,21,38));
        root.addView(web, new FrameLayout.LayoutParams(-1,-1));
        setContentView(root);
        root.requestApplyInsets();
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                if (PAGE.equals(r.getUrl().toString())) {
                    try { return new WebResourceResponse("text/html","UTF-8",getAssets().open("index.html")); }
                    catch (IOException ignored) { }
                }
                return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",null,new ByteArrayInputStream(new byte[0]));
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !PAGE.equals(r.getUrl().toString());
            }
        });
        web.addJavascriptInterface(new Bridge(), "VigaAndroid");
        if(state!=null) {
            String path=state.getString("pendingPath");
            if(path!=null) { File f=new File(path); if(f.isFile()) { pendingFile=f; exporting.set(true); } }
        }
        web.loadUrl(PAGE);
    }

    private void message(String text) {
        runOnUiThread(() -> {
            if(isFinishing() || isDestroyed()) return;
            Toast.makeText(this,text,Toast.LENGTH_LONG).show();
            web.evaluateJavascript("window.vigaNativeStatus && window.vigaNativeStatus("+JSONObject.quote(text)+")",null);
        });
    }

    private final class Bridge {
        @JavascriptInterface public void saveFile(String encoded, String name, String mime) {
            if(!"application/pdf".equals(mime) && !"video/webm".equals(mime)) { message("Tipo de archivo no admitido."); return; }
            if(encoded==null || encoded.length()>MAX_ENCODED) { message("Archivo demasiado grande para exportar."); return; }
            if(!exporting.compareAndSet(false,true)) { message("Ya hay un guardado en curso."); return; }
            String ext="application/pdf".equals(mime)?".pdf":".webm";
            String safe=(name==null?"VIGA_XZ":name).replaceAll("[^A-Za-z0-9._-]","_");
            if(safe.length()>110) safe=safe.substring(0,110);
            if(!safe.toLowerCase(java.util.Locale.ROOT).endsWith(ext)) safe+=ext;
            final String filename=safe;
            // JavascriptInterface runs off the UI thread.
            try {
                int comma=encoded.indexOf(',');
                if(encoded.startsWith("data:") && comma>=0) encoded=encoded.substring(comma+1);
                byte[] bytes=Base64.decode(encoded,Base64.DEFAULT);
                if(bytes.length==0) throw new IOException("empty file");
                if("application/pdf".equals(mime) && (bytes.length<5 || bytes[0]!='%' || bytes[1]!='P' || bytes[2]!='D' || bytes[3]!='F' || bytes[4]!='-')) throw new IOException("invalid PDF");
                File tmp=File.createTempFile("viga_export_",ext,getCacheDir());
                try(FileOutputStream out=new FileOutputStream(tmp)) { out.write(bytes); }
                runOnUiThread(() -> {
                    if(isFinishing() || isDestroyed()) { tmp.delete(); exporting.set(false); return; }
                    pendingFile=tmp;
                    Intent pick=new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    pick.addCategory(Intent.CATEGORY_OPENABLE);
                    pick.setType(mime); pick.putExtra(Intent.EXTRA_TITLE,filename);
                    try { startActivityForResult(pick,CREATE_FILE); }
                    catch(Exception e) { cleanup(); message("No hay un gestor de archivos disponible."); }
                });
            } catch(Exception e) { exporting.set(false); message("No se pudo preparar el archivo."); }
        }
        @JavascriptInterface public void printReport() {
            runOnUiThread(() -> {
                try { PrintManager pm=(PrintManager)getSystemService(PRINT_SERVICE); pm.print("VIGA XZ - Informe",web.createPrintDocumentAdapter("VIGA XZ"),null); }
                catch(Exception e) { message("No se pudo abrir la impresión de Android."); }
            });
        }
    }
    private void cleanup() {
        if(pendingFile!=null) pendingFile.delete();
        pendingFile=null; exporting.set(false);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request!=CREATE_FILE) return;
        if(result!=RESULT_OK || data==null || data.getData()==null || pendingFile==null) {
            cleanup(); message("Guardado cancelado."); return;
        }
        final File source=pendingFile;
        final Uri destination=data.getData();
        new Thread(() -> {
            boolean ok=false;
            try(InputStream in=new FileInputStream(source); OutputStream out=getContentResolver().openOutputStream(destination,"w")) {
                if(out==null) throw new IOException("No output stream");
                byte[] buffer=new byte[65536]; int n;
                while((n=in.read(buffer))!=-1) out.write(buffer,0,n);
                out.flush(); ok=true;
            } catch(Exception ignored) { }
            final boolean saved=ok;
            runOnUiThread(() -> { cleanup(); message(saved?"Archivo guardado correctamente.":"No se pudo guardar el archivo."); });
        },"VigaExport").start();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        if(pendingFile!=null) state.putString("pendingPath",pendingFile.getAbsolutePath());
        super.onSaveInstanceState(state);
    }
    @Override public void onBackPressed() {
        web.evaluateJavascript("(function(){let b=document.getElementById('closeReport30');if(b){b.click();return true}let z=document.querySelector('.viz.viz-full .vz-close');if(z){z.click();return true}let m=document.querySelector('.modal-backdrop.show .closebtn');if(m){m.click();return true}return false})()", result -> {
            if(!"true".equals(result)) new AlertDialog.Builder(this).setTitle("Salir de VIGA XZ").setMessage("Guarda tu ejercicio en Carpeta antes de salir.").setNegativeButton("Continuar",null).setPositiveButton("Salir",(d,w)->finish()).show();
        });
    }
    @Override protected void onDestroy() { if(web!=null){web.removeJavascriptInterface("VigaAndroid");web.destroy();} super.onDestroy(); }
}
