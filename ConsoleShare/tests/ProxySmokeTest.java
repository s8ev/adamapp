package jp.consoleshare.app;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
public class ProxySmokeTest {
    static byte[] bytes(String s){return s.getBytes(StandardCharsets.US_ASCII);}
    static String line(InputStream i)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();int c;while((c=i.read())!=-1){if(c=='\n')break;b.write(c);}return b.toString("US-ASCII").replace("\r","");}
    static Socket open(int port)throws IOException{Socket s=new Socket(InetAddress.getLoopbackAddress(),port);s.setSoTimeout(4000);return s;}
    static void check(boolean b,String test){if(!b)throw new AssertionError(test);System.out.println("PASS: "+test);}
    public static void main(String[] args)throws Exception{
        ExecutorService server=Executors.newSingleThreadExecutor();
        try(ServerSocket origin=new ServerSocket(0,10,InetAddress.getLoopbackAddress());HttpProxy proxy=new HttpProxy(InetAddress.getLoopbackAddress(),0,(h,p)->open(origin.getLocalPort()))){
            Future<String> request=server.submit(()->{try(Socket s=origin.accept()){s.setSoTimeout(4000);InputStream in=s.getInputStream();String first=line(in);String h;while(!(h=line(in)).isEmpty()){}s.getOutputStream().write(bytes("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nOK"));return first;}});
            try(Socket c=open(proxy.port())){c.getOutputStream().write(bytes("GET http://example.com/hello?q=1 HTTP/1.1\r\nHost: example.com\r\n\r\n"));String response=new String(c.getInputStream().readAllBytes(),StandardCharsets.US_ASCII);check(response.endsWith("OK"),"HTTP response forwarded");check(request.get(3,TimeUnit.SECONDS).equals("GET /hello?q=1 HTTP/1.1"),"HTTP absolute URL rewritten");}
            Future<?> echo=server.submit(()->{try(Socket s=origin.accept()){s.setSoTimeout(4000);byte[] got=s.getInputStream().readNBytes(4);s.getOutputStream().write(got);}catch(IOException e){throw new RuntimeException(e);}});
            try(Socket c=open(proxy.port())){c.getOutputStream().write(bytes("CONNECT example.com:443 HTTP/1.1\r\nHost: example.com:443\r\n\r\n"));InputStream in=c.getInputStream();check(line(in).contains("200"),"CONNECT established");check(line(in).isEmpty(),"CONNECT header terminator");c.getOutputStream().write(bytes("ping"));check(new String(in.readNBytes(4),StandardCharsets.US_ASCII).equals("ping"),"CONNECT bidirectional data");echo.get(3,TimeUnit.SECONDS);}
            try(Socket c=open(proxy.port())){c.getOutputStream().write(bytes("CONNECT example.com:22 HTTP/1.1\r\n\r\n"));check(line(c.getInputStream()).contains("400"),"unsupported port rejected");}
        }finally{server.shutdownNow();}
    }
}
