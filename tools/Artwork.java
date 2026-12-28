import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Random;
import javax.imageio.ImageIO;

// Run from the repository root with java tools/Artwork.java
public class Artwork {
    static final File dir = new File("app/src/main/res/drawable-nodpi");
    static final Random random = new Random(302);
    static double sat(double v) { return Math.min(1, Math.max(0, v)); }
    static int mix(int a, int b, double p) {
        p = sat(p);
        int rgb=0;
        for (int i=0;i<24;i+=8)
            rgb |= ((int)(((a>>i)&255)*(1-p)+((b>>i)&255)*p)) << i;
        return rgb;
    }
    static int grain(int c, double n) {
        int rgb=0;
        for (int i=0;i<24;i+=8)
            rgb |= Math.max(0,Math.min(255,(int)(((c>>i)&255)+n))) << i;
        return rgb;
    }
    static double glow(double x,double y) { return Math.exp(-x*x-y*y); }
    static void wallpaper() throws Exception {
        BufferedImage im = new BufferedImage(1080,1920,BufferedImage.TYPE_INT_RGB);
        for(int j=0;j<1920;j++) for(int i=0;i<1080;i++){
            double x=i/1080., y=j/1920.;
            double line=y-.37+.20*x+.04*Math.sin(x*5);
            int c=mix(0x291822,0xb34117,glow((x-.8)*1.5,y*3));
            c=mix(c,0xffac5b,glow((x-.86)*2.1,(y-.055)*6));
            c=mix(c,0xe68c47,.64*glow((x-.32)*1.8,line*14));
            c=mix(c,0x100b10,.94*glow((x-.66)*1.1,(line-.13)*9));
            c=mix(c,0x0b090b,(y-.31)*1.85);
            c=mix(c,0x783c28,.35*glow((x+.08)*2.5,(y-.80)*7));
            im.setRGB(i,j,grain(c,random.nextGaussian()*2.2));
        }
        ImageIO.write(im,"jpg",new File(dir,"dusk.jpg"));
    }
    static void cover(int seed,int sky,int haze,int ink) throws Exception {
        final int s=900;
        BufferedImage im=new BufferedImage(s,s,BufferedImage.TYPE_INT_RGB);
        double[][] ridge=new double[7][s];
        for(int k=0;k<7;k++) {
            double phase=random.nextDouble()*7;
            for(int i=0;i<s;i++){
                double x=i/(double)s;
                double h=.48+.076*k+.077*Math.sin(x*5+phase)+.048*Math.sin(x*9+phase*2);
                for(double f=18;f<2500;f*=1.83) h+=.24*Math.sin(x*f+phase*f)/Math.pow(f,.79);
                ridge[k][i]=h;
            }
        }
        for(int j=0;j<s;j++) for(int i=0;i<s;i++){
            double x=i/(double)s,y=j/(double)s;
            double r=Math.hypot(x-.50,y-.405);
            int c=mix(sky,haze,y*1.83+.2*glow((x-.5)*3,(y-.4)*6));
            c=mix(c,0xffefd5,.2*glow(r*5,0));
            if(r<.159)c=mix(0xffffef,0xffdeb2,y);
            for(int k=0;k<7;k++) if(y>=ridge[k][i]){
                double fog=sat((y-ridge[k][i])*4);
                c=mix(haze,ink,Math.pow((k+1)/7.,.85)-fog*(6-k)*.039);
            }
            double d=Math.hypot(x-.5,y-.5);
            if(d>.32&&d<.48&&((int)(d*680))%9==0)c=mix(c,0xffffff,.095);
            im.setRGB(i,j,grain(c,random.nextGaussian()*5));
        }
        ImageIO.write(im,"jpg",new File(dir,"ridge"+seed+".jpg"));
    }
    public static void main(String[] args) throws Exception {
        dir.mkdirs();
        wallpaper();
        cover(0,0x422734,0xff924c,0x140e1c);
        cover(1,0x172b46,0x96ccd2,0x0c1829);
        cover(2,0x40274a,0xe998ac,0x20172e);
        cover(3,0x163031,0xc0cf9d,0x091b1e);
        cover(4,0x6a2a19,0xffca79,0x270f15);
    }
}
