package dev.linuxpocket;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
public class Frame implements Rfb.Screen {
    BufferedImage image;boolean hasPixels;
    Rfb r=new Rfb();
    int want;boolean requested;
    static class Done extends RuntimeException {}
    public void resize(int w,int h){hasPixels=false;image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);}
    public void pixels(int x,int y,int w,int h,byte[] bytes){
        hasPixels=true;for(int i=0;i<w*h;i++){
            int n=(bytes[i*2]&255)|((bytes[i*2+1]&255)<<8);
            image.setRGB(x+i%w,y+i/w,((n&63488)<<8)|((n&2016)<<5)|((n&31)<<3));
        }
    }
    public void frame(){
        if(hasPixels&&(want==0||image.getWidth()==want))throw new Done();
        if(want!=0&&!requested){
            requested=true;
            try{r.geometry(want,want==768?1024:720);}
            catch(Exception e){throw new AssertionError(e);}
        }
    }
    public static void main(String[] args)throws Exception{
        Frame f=new Frame();
        Rfb r=f.r; if(args.length>3)f.want=Integer.parseInt(args[3]);
        try{r.run(Integer.parseInt(args[0]),args[1],f);}
        catch(Done d){ImageIO.write(f.image,"png",new File(args[2]));}
        finally{r.close();}
    }
}
