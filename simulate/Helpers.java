import javassist.*; 
public class Helpers { public static void main(String[] a) throws Exception { ClassPool p=new ClassPool(true); p.insertClassPath(a[0]); p.appendClassPath(a[1]); p.appendClassPath(a[3]);
 String[][] h={{"Pm","android.content.pm.PackageManager"},{"Cr","android.content.ContentResolver"},{"Win","android.view.Window"},{"U","android.net.Uri"},{"Li","android.view.LayoutInflater"},{"Wm",null},{"UB","android.net.Uri$Builder"}};
 for(String[] x:h){ CtClass c=p.makeClass("sim."+x[0]); if(x[1]==null) c.addInterface(p.get("android.view.WindowManager")); else { CtClass s=p.get(x[1]); c.setSuperclass(s);} 
  CtClass s=x[1]==null?p.get("android.view.WindowManager"):p.get(x[1]); java.util.Set<String> seen=new java.util.HashSet<>(); for(CtMethod m:s.getMethods()) if(Modifier.isAbstract(m.getModifiers())&&seen.add(m.getName()+m.getSignature())){ CtMethod q=CtNewMethod.copy(m,c,null); q.setModifiers(m.getModifiers()&~Modifier.ABSTRACT); String b;
   if(x[0].equals("Pm")&&m.getName().equals("queryIntentActivities")) b="{ java.util.ArrayList l=new java.util.ArrayList(); l.add(sim.Sim.fresh(android.content.pm.ResolveInfo.class)); return l; }";
   else if(x[0].equals("Pm")&&m.getName().equals("getLaunchIntentForPackage")) b="return new android.content.Intent();";
   else b="{ "+(m.getReturnType()==CtClass.voidType?"":"return ($r)")+" sim.Sim.call(\""+(x[1]==null?"android.view.WindowManager":x[1])+"\",\""+m.getName()+"\",$type,$0,$args); }";
   q.setBody(b); c.addMethod(q);} c.writeFile(a[2]); } } }
