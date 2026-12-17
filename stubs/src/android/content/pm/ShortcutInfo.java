package android.content.pm;
public final class ShortcutInfo implements android.os.Parcelable {
 ShortcutInfo(){}
 public String getId(){throw new RuntimeException();}
 public String getPackage(){throw new RuntimeException();}
 public CharSequence getShortLabel(){throw new RuntimeException();}
 public CharSequence getLongLabel(){throw new RuntimeException();}
 public android.os.UserHandle getUserHandle(){throw new RuntimeException();}
 public boolean isEnabled(){throw new RuntimeException();}
 public boolean isDynamic(){throw new RuntimeException();}
 public int getRank(){throw new RuntimeException();}
 public int describeContents(){throw new RuntimeException();}
 public void writeToParcel(android.os.Parcel p,int f){throw new RuntimeException();}
 public static class Builder {
  public Builder(android.content.Context c,String id){}
  public Builder setShortLabel(CharSequence s){throw new RuntimeException();}
  public Builder setIcon(android.graphics.drawable.Icon s){throw new RuntimeException();}
  public Builder setIntent(android.content.Intent s){throw new RuntimeException();}
  public Builder setRank(int s){throw new RuntimeException();}
  public ShortcutInfo build(){throw new RuntimeException();}
 }
}
