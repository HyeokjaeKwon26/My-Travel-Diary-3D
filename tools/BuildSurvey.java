import java.nio.file.*;
import java.io.*;
import java.util.regex.*;
import static java.lang.Math.*;

/** Run java tools/BuildSurvey.java from the project root after updating the bundled elevation survey. */
public class BuildSurvey {
    static int rows,cols;
    static float[] heights;
    static double number(String s, String name) {
        var m=Pattern.compile("\""+name+"\"\\s*:\\s*(-?[\\d.]+)").matcher(s);
        if(!m.find()) throw new IllegalArgumentException(name);
        return Double.parseDouble(m.group(1));
    }
    static float cubic(float a,float b,float c,float d,float t) {
        return b+.5f*t*(c-a+t*(2*a-5*b+4*c-d+t*(3*(b-c)+d-a)));
    }
    static float at(int x,int y){return heights[min(rows-1,max(0,y))*cols+min(cols-1,max(0,x))];}
    static float line(int x,int y,float t){return cubic(at(x-1,y),at(x,y),at(x+1,y),at(x+2,y),t);}
    static double y(double lat) {
        double q=tan(toRadians(lat));
        return (1-log(q+sqrt(q*q+1))/PI)*.5;
    }
    static int tone(float level){return max(0,min(255,(int)level));}
    public static void main(String[] args) throws Exception {
        Path dir=Path.of("app/src/main/assets/terrain");
        String s=Files.readString(dir.resolve("grand_canyon.terrain.json"));
        rows=(int)number(s,"rows"); cols=(int)number(s,"columns");
        int w=(cols-1)*3,h=(rows-1)*3;
        String[] vals=s.split("\"heights\"\\s*:\\s*\\[")[1].split("]")[0].split(",");
        if(vals.length!=rows*cols) throw new IOException("DEM count");
        heights=new float[vals.length];
        float high=-Float.MAX_VALUE,low=Float.MAX_VALUE;
        for(int i=0;i<vals.length;i++) {
            float f=heights[i]=Float.parseFloat(vals[i]);
            high=max(high,f);low=min(low,f);
        }
        float[] grid=new float[w*h];
        for(int j=0;j<h;j++) for(int i=0;i<w;i++) {
            int x=i/3,v=j/3;
            float t=(i%3+.5f)/3;
            grid[j*w+i]=cubic(line(x,v-1,t),line(x,v,t),line(x,v+1,t),line(x,v+2,t),(j%3+.5f)/3);
        }
        double left=(number(s,"west")+180)/360,right=(number(s,"east")+180)/360;
        double top=y(number(s,"north")),bottom=y(number(s,"south"));
        float metres=(float)(40075017*cos(atan(sinh(PI*(1-top-bottom)))));
        float east=(float)(2*metres*(right-left)/w),south=(float)(2*metres*(bottom-top)/h);
        try(var out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(dir.resolve("grand_canyon.survey"))))) {
            out.writeInt(0x53445231);out.writeDouble(left);out.writeDouble(right);out.writeDouble(top);out.writeDouble(bottom);
            out.writeInt(w);out.writeInt(h);
            for(int j=0;j<h;j++) for(int i=0;i<w;i++){
                int k=j*w+i,edge=min(min(i,w-1-i),min(j,h-1-j));
                if(edge==0){out.writeInt(0);continue;}
                float dx=(grid[k+1]-grid[k-1])/east,dy=(grid[k+w]-grid[k-w])/south;
                float light=(.75f+1.25f*dx+.92f*dy)/(float)sqrt(1f+3.8f*(dx*dx+dy*dy))-.75f;
                float gain=max(-117f,min(62f,light*116));
                float v=max(0f,min(1f,(grid[k]-low)/max(1f,high-low)));
                int alpha=(int)(min(1f,edge/35f)*min(1f,.29f+abs(light)*1.75f)*238);
                out.writeInt(alpha<<24|tone(177+43*v+gain)<<16|tone(119+84*v+gain)<<8|tone(82+94*v+gain));
            }
        }
    }
}
