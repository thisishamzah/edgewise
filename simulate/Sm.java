import javassist.*;
public class Sm { public static void main(String[] a) throws Exception { ClassPool p=new ClassPool(true); p.insertClassPath(a[0]); CtClass c=p.makeClass("sim.Sm"); c.setSuperclass(p.get("android.hardware.SensorManager")); c.addConstructor(CtNewConstructor.make("public Sm(){ super(); }",c)); c.writeFile(a[1]); } }
