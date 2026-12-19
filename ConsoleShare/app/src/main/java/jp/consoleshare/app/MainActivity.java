package jp.consoleshare.app;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.*;
import android.net.wifi.*;
import android.os.*;
import android.provider.Settings;
import android.util.SparseIntArray;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;

public final class MainActivity extends Activity {
    private static final int BG=0xff101923, PANEL=0xff192735, FG=0xffeaf3f8, MUTED=0xffa8bdca, ACCENT=0xff62dbc4;
    private static final int PORT=8080;
    private WifiManager wifi;
    private ConnectivityManager cm;
    private WifiManager.LocalOnlyHotspotReservation reservation;
    private HttpProxy proxy;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SecureRandom random = new SecureRandom();
    private TextView state, detail, ssidText, passText, proxyText;
    private Button start, stop, copy;
    private RadioGroup radios;
    private String ssid="", password="", proxyHost="";
    private boolean running=false, pending=false, destroyed=false;
    private int generation=0, selectedTransport=NetworkCapabilities.TRANSPORT_WIFI;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        wifi=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
        cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();
    }
    private int dp(float n) { return (int)(n*getResources().getDisplayMetrics().density+0.5f); }
    private GradientDrawable shape(int color, int radius) { GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d; }
    private TextView text(String t,int size,int color) { TextView v=new TextView(this); v.setText(t); v.setTextSize(size); v.setTextColor(color); v.setLineSpacing(dp(3),1); return v; }
    private TextView heading(String t,int size) { TextView v=text(t,size,FG); v.setTypeface(null,Typeface.BOLD); return v; }
    private LinearLayout column() { LinearLayout l=new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private void add(LinearLayout l,View v,int top) { LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2); p.topMargin=dp(top); l.addView(v,p); }
    private LinearLayout panel() { LinearLayout l=column(); l.setBackground(shape(PANEL,18)); l.setPadding(dp(18),dp(18),dp(18),dp(18)); return l; }
    private Button button(String t,boolean primary) { Button b=new Button(this); b.setAllCaps(false); b.setText(t); b.setTextSize(16); b.setTextColor(primary?BG:FG); b.setBackgroundTintList(ColorStateList.valueOf(primary?ACCENT:0xff2a4050)); b.setMinHeight(dp(52)); return b; }
    private TextView field(LinearLayout l,String name) { add(l,text(name,13,MUTED),16); TextView v=heading("—",19); v.setTextIsSelectable(true); add(l,v,3); return v; }
    private void buildUi() {
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true); scroll.setBackgroundColor(BG);
        LinearLayout root=column(); root.setPadding(dp(20),dp(24),dp(20),dp(24)); scroll.addView(root,new ScrollView.LayoutParams(-1,-2));
        scroll.setOnApplyWindowInsetsListener((view,insets)->{ android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()); root.setPadding(dp(20)+i.left,dp(24)+i.top,dp(20)+i.right,dp(24)+i.bottom); return insets; });
        setContentView(scroll);
        add(root,heading("ConsoleShare",32),0); add(root,text("ゲーム機向け Wi-Fi共有（実験版）",14,MUTED),4);
        LinearLayout p=panel(); add(root,p,24); state=heading("停止中",22); add(p,state,0); detail=text("共有元を選択して開始してください。",14,MUTED); add(p,detail,8);
        radios=new RadioGroup(this); radios.setOrientation(RadioGroup.VERTICAL);
        RadioButton rbWifi=new RadioButton(this); rbWifi.setId(View.generateViewId()); rbWifi.setText("接続中のWi-Fiを共有"); rbWifi.setTextColor(FG); radios.addView(rbWifi);
        RadioButton rbMobile=new RadioButton(this); rbMobile.setId(View.generateViewId()); rbMobile.setText("モバイルデータを共有"); rbMobile.setTextColor(FG); radios.addView(rbMobile); radios.check(rbWifi.getId());
        radios.setOnCheckedChangeListener((g,id)->selectedTransport=id==rbWifi.getId()?NetworkCapabilities.TRANSPORT_WIFI:NetworkCapabilities.TRANSPORT_CELLULAR); add(p,radios,12);
        start=button("共有ネットワークを開始",true); start.setOnClickListener(v->begin()); add(p,start,12);
        stop=button("停止",false); stop.setEnabled(false); stop.setOnClickListener(v->reset("停止中","共有を終了しました。")); add(p,stop,4);
        LinearLayout info=panel(); add(root,info,14); add(info,heading("PS5への接続情報",19),0);
        ssidText=field(info,"Wi-Fi名（SSID）"); passText=field(info,"パスワード（WPA2）"); proxyText=field(info,"プロキシサーバー（IP : ポート）");
        copy=button("接続情報をコピー",false); copy.setEnabled(false); copy.setOnClickListener(v->{ ClipboardManager cl=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE); cl.setPrimaryClip(ClipData.newPlainText("ConsoleShare", "SSID: "+ssid+"\nPassword: "+password+"\nProxy: "+proxyHost+":"+PORT)); }); add(info,copy,16);
        add(info,text("PS5でWi-Fiを選択 → 詳細設定 → プロキシサーバーを使用する → 上記IPとポートを入力。IPとDNSは自動。",14,MUTED),16);
        LinearLayout nativePanel=panel(); add(root,nativePanel,14); add(nativePanel,heading("通常のテザリング",19),0); add(nativePanel,text("ゲームのオンライン通信には通常のテザリングを推奨。2.4GHz / WPA2 / 非表示オフを確認してください。",14,MUTED),8);
        Button settings=button("Androidのテザリング設定を開く",false); settings.setOnClickListener(v->{ if (running||pending) reset("停止中","通常のテザリングを使うため停止しました。"); try { startActivity(new Intent("android.settings.TETHER_SETTINGS")); } catch (ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS)); } }); add(nativePanel,settings,12);
        add(root,text("このアプリの独自ネットワークはHTTP/HTTPSプロキシのみ。PSN・オンラインゲーム・UDP通信・PS5での接続診断が成功する保証はありません。利用中はこの画面を開いたままにしてください。",13,MUTED),18);
    }
    private void status(String title,String body) { state.setText(title); detail.setText(body); }
    private void controls(boolean busy,boolean active) { start.setEnabled(!busy&&!active); stop.setEnabled(busy||active); for(int i=0;i<radios.getChildCount();i++)radios.getChildAt(i).setEnabled(!busy&&!active); copy.setEnabled(active); }
    private Network upstream() {
        for (Network n:cm.getAllNetworks()) { NetworkCapabilities c=cm.getNetworkCapabilities(n); if(c!=null&&c.hasTransport(selectedTransport)&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))return n; }
        return null;
    }
    private void begin() {
        if (pending||running||destroyed) return;
        if(checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES)!=PackageManager.PERMISSION_GRANTED){ requestPermissions(new String[]{Manifest.permission.NEARBY_WIFI_DEVICES},10); return; }
        if(upstream()==null){ status("共有元に接続できません","選択した通信でインターネットに接続しているか確認してください。"); return; }
        if(wifi==null){status("Wi-Fi機能を利用できません","この機種は対応していません。");return;}
        pending=true; int token=++generation; controls(true,false); status("準備中…","2.4GHzのネットワークを作成しています。");
        Set<String> before=addresses().keySet();
        ssid=String.format(Locale.ROOT,"ConsoleShare-%04d",random.nextInt(10000));
        password=randomPassword();
        try {
            SparseIntArray channels=new SparseIntArray(); channels.put(SoftApConfiguration.BAND_2GHZ,0);
            SoftApConfiguration.Builder builder=new SoftApConfiguration.Builder().setPassphrase(password,SoftApConfiguration.SECURITY_TYPE_WPA2_PSK).setChannels(channels);
            // Custom SSID is a public API on newer Android releases. On Android 16.0,
            // let the system pick the SSID and display the actual name in onStarted.
            try { SoftApConfiguration.Builder.class.getMethod("setWifiSsid", WifiSsid.class).invoke(builder, WifiSsid.fromBytes(ssid.getBytes(StandardCharsets.UTF_8))); }
            catch (ReflectiveOperationException | SecurityException e) { /* framework-provided SSID */ }
            SoftApConfiguration config=builder.build();
            wifi.startLocalOnlyHotspotWithConfiguration(config,getMainExecutor(),new WifiManager.LocalOnlyHotspotCallback(){
                @Override public void onStarted(WifiManager.LocalOnlyHotspotReservation r){ if(token!=generation||destroyed){r.close();return;} reservation=r; SoftApConfiguration actual=r.getSoftApConfiguration(); if(actual.getWifiSsid()!=null)ssid=new String(actual.getWifiSsid().getBytes(),StandardCharsets.UTF_8); password=actual.getPassphrase(); if(actual.isHiddenSsid()||password==null){reset("安全なWi-Fiを作れませんでした","通常のテザリングを試してください。");return;} ssidText.setText(ssid); passText.setText(password); findHotspot(before,token,0); }
                @Override public void onStopped(){if(token==generation)reset("Wi-Fiが停止しました","もう一度開始してください。");}
                @Override public void onFailed(int reason){if(token==generation)reset("Wi-Fi作成に失敗","エラー: "+reason+"。標準テザリングを停止し、再試行してください。");}
            });
            handler.postDelayed(()->{if(token==generation&&pending&&reservation==null)reset("応答がありません","Wi-Fiを切り替えてから再試行してください。");},20000);
        } catch (RuntimeException|LinkageError e) {reset("この端末では作成できません",e.getClass().getSimpleName()+"。通常のテザリングを試してください。");}
    }
    private String randomPassword(){String alphabet="ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";StringBuilder s=new StringBuilder();for(int i=0;i<12;i++)s.append(alphabet.charAt(random.nextInt(alphabet.length())));return s.toString();}
    @Override public void onRequestPermissionsResult(int request,String[] p,int[] grants){super.onRequestPermissionsResult(request,p,grants);if(request==10){if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)begin();else status("権限が必要です","付近のデバイス権限を許可してください。");}}
    private Map<String,Inet4Address> addresses(){ Map<String,Inet4Address> out=new HashMap<>(); try{ Enumeration<NetworkInterface> en=NetworkInterface.getNetworkInterfaces(); if(en!=null) while(en.hasMoreElements()){NetworkInterface ni=en.nextElement(); if(!ni.isUp()||ni.isLoopback())continue; for(InetAddress a:Collections.list(ni.getInetAddresses()))if(a instanceof Inet4Address&&a.isSiteLocalAddress())out.put(ni.getName()+"/"+a.getHostAddress(),(Inet4Address)a);}}catch(SocketException ignored){}return out; }
    private Inet4Address discover(Set<String> before){ Set<String> used=new HashSet<>(); for(Network n:cm.getAllNetworks()){LinkProperties p=cm.getLinkProperties(n);if(p!=null&&p.getInterfaceName()!=null)used.add(p.getInterfaceName());} List<Inet4Address> choices=new ArrayList<>(); for(Map.Entry<String,Inet4Address> x:addresses().entrySet()){String name=x.getKey().split("/",2)[0];if(!used.contains(name)&&!before.contains(x.getKey())&&name.matches("(?i)(ap|wlan|swlan|softap|wifi).*"))choices.add(x.getValue());}return choices.size()==1?choices.get(0):null; }
    private void findHotspot(Set<String> before,int token,int attempts){
        if(token!=generation||destroyed)return; Inet4Address ip=discover(before); Network net=upstream();
        if(ip==null||net==null){ if(attempts<24){handler.postDelayed(()->findHotspot(before,token,attempts+1),500);return;} reset("通信共有を開始できません",ip==null?"Wi-Fi側のIPを安全に識別できませんでした。":"端末がWi-Fi共有と共有元通信を同時に維持できませんでした。"); return; }
        try{proxy=new HttpProxy(ip,PORT,(host,port)->connectUpstream(net,host,port));proxyHost=ip.getHostAddress();proxyText.setText(proxyHost+" : "+PORT);pending=false;running=true;controls(false,true);status("Wi-Fi発信中","PS5の一覧に表示されるSSIDです。HTTPS/HTTPプロキシを試せる状態になりました。"); monitor(net,token);}
        catch(IOException e){reset("プロキシを開始できません","内部ポートを開けませんでした。再試行してください。");}
    }
    private static Socket connectUpstream(Network net,String host,int port)throws IOException {IOException last=new IOException("No public address");for(InetAddress a:net.getAllByName(host)){byte[] raw=a.getAddress();if(a.isAnyLocalAddress()||a.isLoopbackAddress()||a.isLinkLocalAddress()||a.isSiteLocalAddress()||a.isMulticastAddress()||(raw.length==16&&(raw[0]&0xfe)==0xfc))continue;Socket s=net.getSocketFactory().createSocket();try{s.connect(new InetSocketAddress(a,port),12000);return s;}catch(IOException e){last=e;try{s.close();}catch(IOException ignored){}}}throw last;}
    private void monitor(Network net,int token){handler.postDelayed(()->{if(token!=generation||!running)return;NetworkCapabilities c=cm.getNetworkCapabilities(net);if(c==null||!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)){reset("共有元との接続が切れました","Wi-Fiまたはモバイルデータに接続し直してから開始してください。");}else monitor(net,token);},4000);}
    private void reset(String title,String body){++generation;pending=false;running=false;if(proxy!=null){proxy.close();proxy=null;}if(reservation!=null){WifiManager.LocalOnlyHotspotReservation r=reservation;reservation=null;r.close();}ssid="";password="";proxyHost="";ssidText.setText("—");passText.setText("—");proxyText.setText("—");controls(false,false);status(title,body);}
    @Override protected void onDestroy(){destroyed=true;handler.removeCallbacksAndMessages(null);reset("停止中","");super.onDestroy();}
}
