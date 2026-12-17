package dev.linuxpocket;
class Native {
    public static void main(String[] args) {
        byte[] source={0,-8,-32,7,31,0};
        int[] rgb=new int[3];
        if(Pixels.expand(source,rgb,4) || Pixels.expand(null,rgb,3) ||
           !Pixels.expand(source,rgb,3) || rgb[0]!=0xffff0000 ||
           rgb[1]!=0xff00ff00 || rgb[2]!=0xff0000ff) throw new AssertionError();
        System.out.println("JNI RGB565 OK");
    }
}
