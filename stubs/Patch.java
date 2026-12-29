import javassist.*; import javassist.bytecode.*;
public class Patch { 
 static void m(CtClass c,String sig,String gen) throws Exception { CtMethod x=CtMethod.make(sig,c); if(gen!=null)x.setGenericSignature(gen); c.addMethod(x);}
 public static void main(String[] a) throws Exception {
  ClassPool p=new ClassPool(); p.appendClassPath(a[0]); p.appendClassPath(a[1]); String o=a[2];
  CtClass v=p.get("android.view.View"); m(v,"public void setSystemGestureExclusionRects(java.util.List r){}","(Ljava/util/List<Landroid/graphics/Rect;>;)V"); v.writeFile(o);
  CtClass c=p.get("android.content.Context"); m(c,"public abstract android.content.ComponentName startForegroundService(android.content.Intent i);",null); c.writeFile(o);
  CtClass cw=p.get("android.content.ContextWrapper"); m(cw,"public android.content.ComponentName startForegroundService(android.content.Intent i){return null;}",null); cw.writeFile(o);
  CtClass nm=p.get("android.app.NotificationManager"); m(nm,"public void createNotificationChannel(android.app.NotificationChannel i){}",null);
  CtField f=CtField.make("public static final int IMPORTANCE_MIN = 1;",nm); nm.addField(f); m(nm,"public boolean areNotificationsEnabled(){return false;}",null); nm.writeFile(o);
  CtClass nb=p.get("android.app.Notification$Builder"); nb.addConstructor(CtNewConstructor.make("public Builder(android.content.Context c,String s){ this(c); }",nb)); nb.writeFile(o);
  CtClass lp=p.get("android.view.WindowManager$LayoutParams"); lp.addField(CtField.make("public static final int TYPE_APPLICATION_OVERLAY = 2038;",lp)); lp.addField(CtField.make("public int layoutInDisplayCutoutMode;",lp)); m(lp,"public void setBlurBehindRadius(int i){}",null); m(lp,"public void setFitInsetsTypes(int i){}",null); lp.writeFile(o);
  CtClass win=p.get("android.view.Window"); m(win,"public void setDecorFitsSystemWindows(boolean b){}",null); m(win,"public android.view.WindowInsetsController getInsetsController(){return null;}",null); win.writeFile(o);
  CtClass wi=p.get("android.view.WindowInsets"); CtClass wt=wi.makeNestedClass("Type",true);
  for(String n:new String[]{"systemBars","ime","displayCutout","systemGestures"}) m(wt,"public static int "+n+"(){return 0;}",null); wt.writeFile(o);
  m(wi,"public android.graphics.Insets getInsets(int t){return null;}",null); wi.writeFile(o);
  CtClass no=p.get("android.app.Notification"); m(no,"public String getShortcutId(){return null;}",null); no.writeFile(o);
  CtClass rk=p.get("android.service.notification.NotificationListenerService$Ranking"); m(rk,"public boolean canShowBadge(){return false;}",null); rk.writeFile(o);
  CtClass nl=p.get("android.service.notification.NotificationListenerService"); m(nl,"public void onListenerDisconnected(){}",null); nl.writeFile(o);
  CtClass wp=p.get("android.app.WallpaperManager"); m(wp,"public android.app.WallpaperColors getWallpaperColors(int w){return null;}",null); wp.writeFile(o);
  CtClass co=p.get("android.graphics.Color"); m(co,"public int toArgb(){return 0;}",null); co.writeFile(o);
  CtClass wmg=p.get("android.view.WindowManager"); m(wmg,"public abstract android.view.WindowMetrics getCurrentWindowMetrics();",null); wmg.writeFile(o);
  CtClass am=p.get("android.app.AlarmManager"); m(am,"public boolean canScheduleExactAlarms(){return false;}",null); am.writeFile(o);
  CtClass acm=p.get("android.app.ActivityManager"); m(acm,"public java.util.List getHistoricalProcessExitReasons(String p,int i,int n){return null;}","(Ljava/lang/String;II)Ljava/util/List<Landroid/app/ApplicationExitInfo;>;"); acm.writeFile(o);
  CtClass sv=p.get("android.app.Service"); m(sv,"public final void startForeground(int i,android.app.Notification n,int t){}",null); sv.writeFile(o);
  CtClass cd=p.get("android.content.ClipDescription"); m(cd,"public long getTimestamp(){return 0L;}",null); m(cd,"public android.os.PersistableBundle getExtras(){return null;}",null); m(cd,"public int getClassificationStatus(){return 0;}",null); m(cd,"public float getConfidenceScore(String e){return 0f;}",null); cd.writeFile(o);
  CtClass ms=p.get("android.provider.MediaStore"); m(ms,"public static long getGeneration(android.content.Context c,String v){return 0L;}",null); m(ms,"public static String getVersion(android.content.Context c,String v){return null;}",null); m(ms,"public static android.app.PendingIntent createDeleteRequest(android.content.ContentResolver r,java.util.Collection u){return null;}","(Landroid/content/ContentResolver;Ljava/util/Collection<Landroid/net/Uri;>;)Landroid/app/PendingIntent;"); ms.writeFile(o);
  CtClass cbm=p.get("android.content.ClipboardManager"); m(cbm,"public void clearPrimaryClip(){}",null); cbm.writeFile(o);
  CtClass en=p.get("android.os.Environment"); m(en,"public static boolean isExternalStorageManager(){return false;}",null); en.writeFile(o);
  CtClass pm=p.get("android.widget.PopupMenu"); pm.setInterfaces(new CtClass[0]); pm.writeFile(o);
  CtClass la=p.get("android.content.pm.LauncherApps");
  CtClass q=la.makeNestedClass("ShortcutQuery",true);
  q.addConstructor(CtNewConstructor.defaultConstructor(q));
  q.addField(CtField.make("public static final int FLAG_MATCH_DYNAMIC = 1;",q)); q.addField(CtField.make("public static final int FLAG_MATCH_PINNED = 2;",q)); q.addField(CtField.make("public static final int FLAG_MATCH_CACHED = 16;",q)); q.addField(CtField.make("public static final int FLAG_MATCH_MANIFEST = 8;",q)); 
  m(q,"public android.content.pm.LauncherApps.ShortcutQuery setQueryFlags(int f){return null;}".replace("LauncherApps.Sh","LauncherApps$Sh"),null);
  m(q,"public android.content.pm.LauncherApps.ShortcutQuery setPackage(String f){return null;}".replace("LauncherApps.Sh","LauncherApps$Sh"),null);
  q.writeFile(o);
  m(la,"public java.util.List getShortcuts(android.content.pm.LauncherApps$ShortcutQuery q, android.os.UserHandle u){return null;}","(Landroid/content/pm/LauncherApps$ShortcutQuery;Landroid/os/UserHandle;)Ljava/util/List<Landroid/content/pm/ShortcutInfo;>;");
  m(la,"public void startShortcut(String p,String i,android.graphics.Rect r,android.os.Bundle b,android.os.UserHandle u){}",null);
  m(la,"public boolean hasShortcutHostPermission(){return false;}",null);
  m(la,"public android.graphics.drawable.Drawable getShortcutIconDrawable(android.content.pm.ShortcutInfo s,int d){return null;}",null);
  m(la,"public java.util.List getProfiles(){return null;}","()Ljava/util/List<Landroid/os/UserHandle;>;");
  la.writeFile(o);
 }}
