package com.licio.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.core.content.FileProvider;
import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.common.api.ApiException;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseException;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.PhoneAuthCredential;
import com.google.firebase.auth.PhoneAuthOptions;
import com.google.firebase.auth.PhoneAuthProvider;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final int FILE_CODE = 1;
    private static final int MIC_CODE = 2;
    private static final int GOOGLE_CODE = 3;
    private static final int CAMERA_CODE = 4;
    private static final int CAMERA_PERMISSION = 5;
    private Uri cameraUri;
    private WebView web;
    private ValueCallback<Uri[]> fileCallback;
    private PermissionRequest micRequest;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        setContentView(web);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(true);
        web.addJavascriptInterface(new Bridge(), "Native");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                String path = url.getPath();
                boolean page = "/index.html".equals(path);
                if (HOST.equals(url.getHost())
                        && (page || "/welcome.jpg".equals(path) || "/splash.jpg".equals(path))) {
                    try {
                        return new WebResourceResponse(page ? "text/html" : "image/jpeg",
                                page ? "utf-8" : null, getAssets().open(path.substring(1)));
                    } catch (IOException e) {
                        return null;
                    }
                }
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                if (HOST.equals(url.getHost())) return false;
                String scheme = url.getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, url));
                    } catch (Exception ignored) {
                    }
                }
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                if (params.isCaptureEnabled()) {
                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        openCamera();
                    } else {
                        requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_PERMISSION);
                    }
                    return true;
                }
                try {
                    startActivityForResult(params.createIntent(), FILE_CODE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                boolean audioOnly = request.getResources().length == 1
                        && PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(request.getResources()[0])
                        && HOST.equals(request.getOrigin().getHost());
                if (!audioOnly) {
                    request.deny();
                } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    request.grant(request.getResources());
                } else {
                    micRequest = request;
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC_CODE);
                }
            }
        });

        web.loadUrl("https://" + HOST + "/index.html");
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (code == CAMERA_PERMISSION) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                openCamera();
            } else {
                finishFile(null);
            }
            return;
        }
        if (code != MIC_CODE || micRequest == null) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            micRequest.grant(micRequest.getResources());
        } else {
            micRequest.deny();
        }
        micRequest = null;
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == FILE_CODE) {
            finishFile(WebChromeClient.FileChooserParams.parseResult(result, data));
        } else if (code == CAMERA_CODE) {
            finishFile(result == RESULT_OK && cameraUri != null ? new Uri[]{cameraUri} : null);
        } else if (code == GOOGLE_CODE) {
            try {
                GoogleSignInAccount account = GoogleSignIn.getSignedInAccountFromIntent(data)
                        .getResult(ApiException.class);
                emit("google", account.getIdToken());
            } catch (ApiException e) {
                emit("error", "تعذر الدخول عبر Google، رمز الخطأ " + e.getStatusCode());
            }
        }
    }

    private void finishFile(Uri[] uris) {
        if (fileCallback == null) return;
        fileCallback.onReceiveValue(uris);
        fileCallback = null;
    }

    private void openCamera() {
        try {
            File photo = new File(getCacheDir(), "photo_" + System.currentTimeMillis() + ".jpg");
            cameraUri = FileProvider.getUriForFile(this, getPackageName() + ".files", photo);
            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, cameraUri);
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(intent, CAMERA_CODE);
        } catch (Exception e) {
            finishFile(null);
        }
    }

    private void emit(final String type, final String value) {
        runOnUiThread(() -> web.evaluateJavascript(
                "window.onNative(" + JSONObject.quote(type) + ","
                        + JSONObject.quote(value == null ? "" : value) + ")", null));
    }

    private class Bridge {
        @JavascriptInterface
        public String config() {
            if (FirebaseApp.getApps(MainActivity.this).isEmpty()) return "";
            FirebaseOptions o = FirebaseApp.getInstance().getOptions();
            try {
                return new JSONObject()
                        .put("apiKey", o.getApiKey())
                        .put("appId", o.getApplicationId())
                        .put("projectId", o.getProjectId())
                        .put("storageBucket", o.getStorageBucket())
                        .toString();
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public void sendCode(final String phone) {
            runOnUiThread(() -> {
                FirebaseAuth auth = FirebaseAuth.getInstance();
                auth.setLanguageCode("ar");
                PhoneAuthProvider.verifyPhoneNumber(PhoneAuthOptions.newBuilder(auth)
                        .setPhoneNumber(phone)
                        .setTimeout(60L, TimeUnit.SECONDS)
                        .setActivity(MainActivity.this)
                        .setCallbacks(new PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                            @Override
                            public void onCodeSent(String id, PhoneAuthProvider.ForceResendingToken token) {
                                emit("sent", id);
                            }

                            @Override
                            public void onVerificationCompleted(PhoneAuthCredential credential) {
                                if (credential.getSmsCode() != null) emit("code", credential.getSmsCode());
                            }

                            @Override
                            public void onVerificationFailed(FirebaseException e) {
                                emit("error", "تعذر إرسال الرمز: " + e.getLocalizedMessage());
                            }
                        })
                        .build());
            });
        }

        @JavascriptInterface
        public void google() {
            runOnUiThread(() -> {
                int id = getResources().getIdentifier("default_web_client_id", "string", getPackageName());
                if (id == 0) {
                    emit("error", "فعّل الدخول عبر Google في Firebase ثم نزّل google-services.json من جديد");
                    return;
                }
                GoogleSignInClient client = GoogleSignIn.getClient(MainActivity.this,
                        new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                                .requestIdToken(getString(id))
                                .requestEmail()
                                .build());
                client.signOut().addOnCompleteListener(t ->
                        startActivityForResult(client.getSignInIntent(), GOOGLE_CODE));
            });
        }
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.goBack()",
                handled -> {
                    if (!"true".equals(handled)) finish();
                });
    }
}