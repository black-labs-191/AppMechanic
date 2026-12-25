package com.blacklabs.appmechanic;

import android.app.Activity;
import java.lang.reflect.*;
import java.util.concurrent.Executors;

/**
 * Google Sign-In (Credential Manager + Google ID token) and Firebase Auth
 * email/password, accessed reflectively so the app compiles and runs in
 * guest mode when no Firebase config (google-services.json) is present.
 * When CI provides the config secret, the google-services plugin generates
 * default_web_client_id / google_app_id resources and these flows go live.
 */
final class AuthHelper {
  interface Callback {
    void onAuth(String name, String email);
    void onError(String message);
  }

  static boolean configured(Activity a) {
    return a.getResources().getIdentifier("google_app_id", "string", a.getPackageName()) != 0
        && a.getResources().getIdentifier("default_web_client_id", "string", a.getPackageName()) != 0;
  }

  private static String configError() {
    return "Online sign-in needs Firebase config in this build. Add the "
        + "FIREBASE_GOOGLE_SERVICES_JSON secret (google-services.json for "
        + "com.blacklabs.appmechanic) and rebuild - guest mode works fully meanwhile.";
  }

  static void signInGoogle(Activity a, Callback cb) {
    if (!configured(a)) { cb.onError(configError()); return; }
    try {
      int idRes = a.getResources().getIdentifier("default_web_client_id", "string", a.getPackageName());
      String serverClientId = a.getString(idRes);

      Class<?> optionBuilder = Class.forName(
          "com.google.android.libraries.identity.googleid.GetGoogleIdOption$Builder");
      Object builder = optionBuilder.getConstructor().newInstance();
      optionBuilder.getMethod("setFilterByAuthorizedAccounts", boolean.class).invoke(builder, false);
      optionBuilder.getMethod("setServerClientId", String.class).invoke(builder, serverClientId);
      optionBuilder.getMethod("setAutoSelectEnabled", boolean.class).invoke(builder, true);
      Object googleIdOption = optionBuilder.getMethod("build").invoke(builder);

      Class<?> requestBuilder = Class.forName("androidx.credentials.GetCredentialRequest$Builder");
      Object reqBuilder = requestBuilder.getConstructor().newInstance();
      Class<?> credentialOption = Class.forName("androidx.credentials.CredentialOption");
      requestBuilder.getMethod("addCredentialOption", credentialOption).invoke(reqBuilder, googleIdOption);
      Object request = requestBuilder.getMethod("build").invoke(reqBuilder);

      Class<?> credentialManager = Class.forName("androidx.credentials.CredentialManager");
      Object manager = credentialManager.getMethod("create", android.content.Context.class).invoke(null, a);
      Class<?> callbackClass = Class.forName("androidx.credentials.CredentialManagerCallback");
      Object callback = Proxy.newProxyInstance(AuthHelper.class.getClassLoader(),
          new Class<?>[]{callbackClass}, (proxy, method, args) -> {
            if (method.getName().equals("onResult")) {
              try {
                Object response = args[0];
                Object credential = response.getClass().getMethod("getCredential").invoke(response);
                Class<?> googleIdTokenCredential = Class.forName(
                    "com.google.android.libraries.identity.googleid.GoogleIdTokenCredential");
                Object tokenCredential = googleIdTokenCredential
                    .getMethod("createFrom", android.os.Bundle.class)
                    .invoke(null, credential.getClass().getMethod("getData").invoke(credential));
                String idToken = (String) tokenCredential.getClass().getMethod("getIdToken").invoke(tokenCredential);
                firebaseSignInWithGoogle(a, idToken, cb);
              } catch (Exception e) {
                cb.onError("Google sign-in failed: " + rootMessage(e));
              }
            } else if (method.getName().equals("onError")) {
              cb.onError("Google sign-in cancelled or unavailable: " + rootMessage((Throwable) args[0]));
            }
            return null;
          });
      Method getCredential = null;
      for (Method m : credentialManager.getMethods())
        if (m.getName().equals("getCredentialAsync") && m.getParameterCount() == 5) getCredential = m;
      if (getCredential == null) throw new NoSuchMethodException("getCredentialAsync");
      getCredential.invoke(manager, a, request, null, Executors.newSingleThreadExecutor(), callback);
    } catch (Exception e) {
      cb.onError("Google sign-in unavailable: " + rootMessage(e));
    }
  }

  private static void firebaseSignInWithGoogle(Activity a, String idToken, Callback cb) throws Exception {
    Class<?> provider = Class.forName("com.google.firebase.auth.GoogleAuthProvider");
    Object credential = provider.getMethod("getCredential", String.class, String.class)
        .invoke(null, idToken, null);
    Object auth = firebaseAuth();
    Class<?> authCredential = Class.forName("com.google.firebase.auth.AuthCredential");
    Object task = auth.getClass().getMethod("signInWithCredential", authCredential).invoke(auth, credential);
    awaitTask(task, cb);
  }

  static void signInEmail(Activity a, String email, String password, Callback cb) {
    if (!configured(a)) { cb.onError(configError()); return; }
    try {
      Object auth = firebaseAuth();
      Object task = auth.getClass()
          .getMethod("signInWithEmailAndPassword", String.class, String.class)
          .invoke(auth, email, password);
      awaitTask(task, cb);
    } catch (Exception e) { cb.onError(rootMessage(e)); }
  }

  static void createAccount(Activity a, String email, String password, Callback cb) {
    if (!configured(a)) { cb.onError(configError()); return; }
    try {
      Object auth = firebaseAuth();
      Object task = auth.getClass()
          .getMethod("createUserWithEmailAndPassword", String.class, String.class)
          .invoke(auth, email, password);
      awaitTask(task, cb);
    } catch (Exception e) { cb.onError(rootMessage(e)); }
  }

  static void resetPassword(Activity a, String email, Callback cb) {
    if (!configured(a)) { cb.onError(configError()); return; }
    try {
      Object auth = firebaseAuth();
      Object task = auth.getClass()
          .getMethod("sendPasswordResetEmail", String.class).invoke(auth, email);
      Class<?> onSuccess = Class.forName("com.google.android.gms.tasks.OnSuccessListener");
      Class<?> onFailure = Class.forName("com.google.android.gms.tasks.OnFailureListener");
      Object success = Proxy.newProxyInstance(AuthHelper.class.getClassLoader(),
          new Class<?>[]{onSuccess}, (p, m, args) -> {
            cb.onError("Password reset email sent to " + email);
            return null;
          });
      Object failure = Proxy.newProxyInstance(AuthHelper.class.getClassLoader(),
          new Class<?>[]{onFailure}, (p, m, args) -> {
            cb.onError(rootMessage((Throwable) args[0]));
            return null;
          });
      task.getClass().getMethod("addOnSuccessListener", onSuccess).invoke(task, success);
      task.getClass().getMethod("addOnFailureListener", onFailure).invoke(task, failure);
    } catch (Exception e) { cb.onError(rootMessage(e)); }
  }

  static void signOut(Activity a) {
    try { firebaseAuth().getClass().getMethod("signOut").invoke(firebaseAuth()); }
    catch (Exception ignored) { }
  }

  private static Object firebaseAuth() throws Exception {
    Class<?> firebaseAuth = Class.forName("com.google.firebase.auth.FirebaseAuth");
    return firebaseAuth.getMethod("getInstance").invoke(null);
  }

  private static void awaitTask(Object task, Callback cb) throws Exception {
    Class<?> onSuccess = Class.forName("com.google.android.gms.tasks.OnSuccessListener");
    Class<?> onFailure = Class.forName("com.google.android.gms.tasks.OnFailureListener");
    Object success = Proxy.newProxyInstance(AuthHelper.class.getClassLoader(),
        new Class<?>[]{onSuccess}, (p, m, args) -> {
          try {
            Object result = args[0];
            Object user = result.getClass().getMethod("getUser").invoke(result);
            String name = user == null ? "" : String.valueOf(
                user.getClass().getMethod("getDisplayName").invoke(user));
            String email = user == null ? "" : String.valueOf(
                user.getClass().getMethod("getEmail").invoke(user));
            cb.onAuth("null".equals(name) ? "" : name, "null".equals(email) ? "" : email);
          } catch (Exception e) {
            cb.onError(rootMessage(e));
          }
          return null;
        });
    Object failure = Proxy.newProxyInstance(AuthHelper.class.getClassLoader(),
        new Class<?>[]{onFailure}, (p, m, args) -> {
          cb.onError(rootMessage((Throwable) args[0]));
          return null;
        });
    task.getClass().getMethod("addOnSuccessListener", onSuccess).invoke(task, success);
    task.getClass().getMethod("addOnFailureListener", onFailure).invoke(task, failure);
  }

  private static String rootMessage(Throwable e) {
    Throwable t = e;
    while (t instanceof InvocationTargetException && ((InvocationTargetException) t).getTargetException() != null)
      t = ((InvocationTargetException) t).getTargetException();
    return t.getMessage() == null ? t.toString() : t.getMessage();
  }
}
