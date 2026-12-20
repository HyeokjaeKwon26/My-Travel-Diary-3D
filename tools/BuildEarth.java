// Offline Web Mercator texture pyramid for My Travel Diary, JDK 17.
// javac BuildEarth.java && java -Xmx2800m BuildEarth world.topo.200407.3x21600x10800.jpg app/src/main/assets
// Source and attribution are recorded in docs/earth-surface.md.
import java.io.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.GZIPInputStream;
import javax.imageio.*;

public final class BuildEarth {
    static final int N=256, WIDTH=21600, HEIGHT=10800;
    static final int[] cover={0xbfca94,0xb4d2b8,0x88b582,0x86b384,0x92b986,0x9fc48c,
            0xc2cb95,0xc8cf9c,0xddd8ae,0xded1c1,0xe9cf9e,0xf8faf8,0x95c1a4,0x9ab99c,0xc2ca97};
    static int clamp(double x) {return Math.min(255,Math.max(0,(int)(x+.5)));}
    static int rgb(double r,double g,double b){return clamp(r)<<16 | clamp(g)<<8 | clamp(b);}
    static final byte[][] topo=new byte[648][];
    static byte[] zones;
    static int[] pixels;
    static int atlas(int src,int x,int y) {
        int red=src>>16 & 255,green=src>>8 & 255,blue=src & 255;
        int type=zones[y/6*3600+x/6]&255;
        int colour=cover[type];
        // Colour is sampled from the ground. The vector shoreline owns all land/water decisions.
        if (blue>green+11 && red<70 && green<110) {red=93;green=121;blue=94;}
        byte[] tile=topo[(y/600)*36+x/600];
        double slope=tile==null?0:((tile[(y%600)*600+x%600]&255)-128)*.62;
        double light=(red*.34+green*.53+blue*.13-93)*.37+slope;
        double forest=Math.min(1,Math.max(0,(green-red+2)*.027));
        double sand=Math.min(1,Math.max(0,(red-green)*.04))*(1-forest);
        double snow=Math.min(1,Math.max(0,(Math.min(red,Math.min(green,blue))-145)*.013));
        double r=202-55*forest+19*sand, g=215-18*forest-16*sand,b=169-27*forest-27*sand;
        return rgb((r*(1-snow)+225*snow)*.81+((colour>>16)&255)*.19+light,
                (g*(1-snow)+235*snow)*.81+((colour>>8)&255)*.19+light,
                (b*(1-snow)+242*snow)*.81+(colour&255)*.19+light);
    }
    static int mean(int a,int b,int c,int d) {
        return ((((a&0xff00ff)+(b&0xff00ff)+(c&0xff00ff)+(d&0xff00ff)+0x20002)>>2)&0xff00ff)
             | ((((a&0xff00)+(b&0xff00)+(c&0xff00)+(d&0xff00)+0x200)>>2)&0xff00);
    }
    static int[] emit(int z,int col,int row,int layer,RandomAccessFile out,long[] offsets) throws IOException {
        int[] area=new int[N*N];
        boolean water=true;
        if(z==6) {
            int res=N<<z;
            for(int j=0;j<N;j++) {
                double wy=(row*N+j+.5)/res;
                double lat=Math.atan(Math.sinh(Math.PI*(1-2*wy)));
                int y=(int)((.5-lat/Math.PI)*HEIGHT);
                for(int i=0;i<N;i++) {
                    int x=(int)((col*N+i+.5)/res*WIDTH);
                    int c=pixels[y*WIDTH+x]&0xffffff;
                    if((c>>16)>25 || zones[(y/6)*3600+x/6]>1)water=false;
                    area[j*N+i]=layer==0 ? atlas(c,x,y) : c;
                }
            }
        } else {
            for(int iy=0;iy<2;iy++) for(int ix=0;ix<2;ix++) {
                int[] part=emit(z+1,col*2+ix,row*2+iy,layer,out,offsets);
                if(part!=null)water=false;
                for(int y=0;y<N;y+=2) for(int x=0;x<N;x+=2) {
                    int k=y*N+x;
                    area[((iy*N+y)/2)*N+(ix*N+x)/2]=part==null?(layer==0?0xb8ccae:0x112b41):
                        mean(part[k],part[k+1],part[k+N],part[k+N+1]);
                }
            }
        }
        if(water)return null;
        int id=layer*5461+((1<<(2*z))-1)/3+(row<<z)+col;
        BufferedImage b=new BufferedImage(N,N,BufferedImage.TYPE_INT_RGB);
        b.setRGB(0,0,N,N,area,0,N);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        ImageIO.write(b,"jpeg",bytes);
        offsets[id]=(out.getFilePointer()<<32)+bytes.size();
        bytes.writeTo(new OutputStream(){
            public void write(int v)throws IOException{out.write(v);}
            public void write(byte[] b,int off,int len)throws IOException{out.write(b,off,len);}
        });
        return area;
    }
    public static void main(String[] args)throws Exception {
        ImageIO.setUseCache(false);
        Path dir=Path.of(args[1]).resolve("environment");
        Path source=Path.of(args[0]);
        String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(source)));
        if(!digest.equals("40a42c4511ccfbcdc6928d026a50da190e718772c7e6141ebd4ee9dbe946eda8"))throw new IOException("Unexpected NASA snapshot");
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(Files.newInputStream(dir.resolve("world.hshade"))))) {
            if(in.readInt()!=0x52454c31)throw new IOException("Wrong relief");
            int[] len=new int[649];
            for(int i=0;i<649;i++)len[i]=in.readInt();
            for(int i=0;i<648;i++) if(len[i]>0) {
                var raster=ImageIO.read(new ByteArrayInputStream(in.readNBytes(len[i]))).getRaster();
                topo[i]=(byte[])raster.getDataElements(0,0,600,600,null);
            }
        }
        try(var in=new GZIPInputStream(Files.newInputStream(dir.resolve("world.bin")))){zones=in.readAllBytes();}
        BufferedImage b=ImageIO.read(source.toFile());
        if(b.getWidth()!=WIDTH || b.getHeight()!=HEIGHT || zones.length!=6480000)throw new IOException();
        pixels=b.getRGB(0,0,WIDTH,HEIGHT,null,0,WIDTH);b.flush();b=null;
        // The GLES globe uses a latitude/longitude mesh at continental scale.
        Path mask=dir.getParent().resolve("earth_3d.png");
        if(Files.isRegularFile(mask)) {
            var coast=ImageIO.read(mask.toFile());
            var physical=new BufferedImage(2048,1024,BufferedImage.TYPE_INT_RGB);
            var orbital=new BufferedImage(2048,1024,BufferedImage.TYPE_INT_RGB);
            for(int j=0;j<1024;j++) for(int i=0;i<2048;i++) {
                int x=(int)((i+.5)*WIDTH/2048),y=(int)((j+.5)*HEIGHT/1024);
                boolean sea=((coast.getRGB(i,j)>>16)&255)<50;
                int raw=pixels[y*WIDTH+x]&0xffffff;
                int a=atlas(raw,x,y);
                physical.setRGB(i,j,sea?0x91c4d8:rgb(.79*(a>>16)+48,.76*((a>>8)&255)+55,.71*(a&255)+73));
                orbital.setRGB(i,j,sea?0x103957:raw);
            }
            ImageIO.write(orbital,"jpeg",dir.resolve("orbital.jpg").toFile());
            ImageIO.write(physical,"jpeg",dir.resolve("physical.jpg").toFile());
        }
        if(args.length>2 && args[2].equals("--globe-only"))return;
        try(RandomAccessFile out=new RandomAccessFile(dir.resolve("earth.atlas").toFile(),"rw")){
            long[] offsets=new long[2*5461];
            out.setLength(0); out.writeInt(0x45415231); out.seek(4L+8L*offsets.length);
            for(int i=0;i<2;i++){emit(0,0,0,i,out,offsets);System.out.println(i+" total bytes "+out.length());}
            out.seek(4);for(long entry:offsets)out.writeLong(entry);
        }
    }
}