import javassist.*; import javassist.bytecode.*; import java.util.*; import java.util.jar.*;
public class MakeFake { public static void main(String[] a) throws Exception {
 ClassPool p=new ClassPool(true); p.insertClassPath(a[0]); p.appendClassPath(a[2]); 
 List<CtClass> done=new ArrayList<>(); JarFile j=new JarFile(a[0]); int n=0,fail=0;
 for(JarEntry e:Collections.list(j.entries())){ String s=e.getName(); if(!s.endsWith(".class")||!(s.startsWith("android/"))) continue; CtClass c=p.get(s.substring(0,s.length()-6).replace('/','.')); if(c.isInterface()) continue;
  c.defrost(); c.getClassFile().setAccessFlags(c.getClassFile().getAccessFlags()&~AccessFlag.FINAL);
  for(Object o:c.getClassFile().getMethods()) ((MethodInfo)o).removeAttribute("MethodParameters");
  for(CtMethod m:c.getDeclaredMethods()){ int f=m.getModifiers(); if(Modifier.isAbstract(f)) continue; if(Modifier.isNative(f)) m.setModifiers(f&~Modifier.NATIVE); m.setModifiers(m.getModifiers()&~Modifier.FINAL); if((f&AccessFlag.SYNTHETIC)!=0) continue;
   String self=Modifier.isStatic(f)?"null":"$0"; try{ m.setBody("{ "+(m.getReturnType()==CtClass.voidType?"":"return ($r)")+" sim.Sim.call(\""+c.getName()+"\",\""+m.getName()+"\",$type,"+self+",$args); }"); n++; }catch(Exception x){ fail++; } }
  for(CtConstructor k:c.getDeclaredConstructors()){ k.setModifiers(Modifier.setPublic(k.getModifiers())); CodeAttribute ca=k.getMethodInfo().getCodeAttribute(); if(ca==null) continue; CodeIterator it=ca.iterator(); int at=-1,last=-1; while(it.hasNext()){ int i=it.next(); if(it.byteAt(i)==Opcode.NEW) at=i; if(it.byteAt(i)==Opcode.ATHROW) last=i; }
    if(at>=0&&last>at){ for(int i=at;i<=last;i++) it.writeByte(Opcode.NOP,i); it.writeByte(Opcode.RETURN,last); ca.setMaxStack(8); try{ k.insertAfter("sim.Sim.init($0,$args);"); }catch(Exception x){ fail++; } } }
  done.add(c); }
 for(CtClass c:done){ c.writeFile(a[1]); c.defrost(); }
 System.out.println(n+" methods simulated, "+fail+" skipped"); } }
