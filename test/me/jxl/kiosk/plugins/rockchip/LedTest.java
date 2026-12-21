// SPDX-License-Identifier: Apache-2.0
package me.jxl.kiosk.plugins.rockchip;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import me.jxl.kiosk.plugins.PluginHost;

public final class LedTest {
    private static final class Host implements PluginHost {
        volatile Map<String,Object> state;
        volatile Map<String,Object> saved;
        volatile String status="";
        /** Listed in the host's catalog, with or without a state. */
        volatile boolean listed;
        /** Acts like a KS host from before stateless lights, which throws on a null state. */
        boolean rejectsNullState;
        final AtomicInteger changes=new AtomicInteger();
        public void showWindow(String a,String b,String c){throw new AssertionError("No overlay required");}
        public void hideWindow(){}
        public void log(String value){}
        public void status(String value,boolean error){status=value;changes.incrementAndGet();}
        public void saveSettings(Map<String,Object> value){saved=new HashMap<>(value);}
        public void publishLight(String key,String name,String[] effects,Map<String,Object> value){
            assert key.equals("panel");
            if(value==null){
                if(rejectsNullState)throw new NullPointerException("state");
                listed=true;state=null;changes.incrementAndGet();return;
            }
            assert name.contains("simulation");
            // The real host (PluginBridge.kt) rejects more than 24 with an
            // unhelpful "Failed requirement." — this mock enforces the same
            // cap so a future effect addition fails here, locally, instead
            // of only on a real device. See ENTITY_EFFECTS in
            // RockchipLedPlugin for why this is 24, not 25.
            assert effects.length<=24:"publishLight effects exceeds the host's 24-effect cap: "+effects.length;
            assert effects.length==24;
            assert !Arrays.asList(effects).contains("None"):"\"None\" should be omitted from the published list, not counted against the cap";
            listed=true;state=new HashMap<>(value);changes.incrementAndGet();
        }
        public void removeLight(String key){listed=false;state=null;changes.incrementAndGet();}
    }
    private static Map<String,Object> defaults(){
        Map<String,Object> s=new HashMap<>();
        s.put("power",false);s.put("color","#00A8FF");s.put("brightness",50);s.put("effect","None");s.put("period",2000);
        s.put("fade",false);s.put("fadeTime",1000);
        s.put("exposeLight",true);s.put("maxDrive",15);s.put("allowRoot",false);s.put("simulation",true);return s;
    }
    private interface Condition{boolean done();}
    private static void waitFor(Condition condition)throws Exception{
        long end=System.nanoTime()+2_000_000_000L;
        while(!condition.done() && System.nanoTime()<end)Thread.sleep(10);
        if(!condition.done())throw new AssertionError("Timed out");
    }
    /** The red output a simulated plugin passes through until it reaches goal, without repeats. */
    private static List<Integer> follow(RockchipLedPlugin plugin,int goal)throws Exception{
        LedTransport.Simulation led=(LedTransport.Simulation)plugin.transport();
        List<Integer> seen=new ArrayList<>();
        long end=System.nanoTime()+2_000_000_000L;
        while(System.nanoTime()<end){
            int red=led.output[0];
            if(seen.isEmpty()||seen.get(seen.size()-1)!=red)seen.add(red);
            if(red==goal)return seen;
            Thread.sleep(5);
        }
        throw new AssertionError("Output never reached "+goal+": "+seen);
    }
    /** Every step moves in direction (1 up, -1 down), with at least one level strictly between 0 and 255. */
    private static boolean ramps(List<Integer> values,int direction){
        boolean partial=false;
        for(int i=0;i<values.size();i++){
            int v=values.get(i);partial|=v>0&&v<255;
            if(i>0&&Integer.compare(v,values.get(i-1))!=direction)return false;
        }
        return partial;
    }
    private static boolean instant(List<Integer> values){
        for(int v:values)if(v!=0&&v!=255)return false;
        return true;
    }
    public static void main(String[] args)throws Exception{
        for(int channel=0;channel<=255;channel++){
            assert LedMath.scale(channel,100,15)>=0 && LedMath.scale(channel,100,15)<=15;
            assert LedMath.scale(channel,0,15)==0;
        }
        assert LedMath.scale(255,100,15)==15;
        assert LedMath.scale(255,100,255)==255;
        assert Arrays.equals(LedMath.color("#12aB00"),new int[]{18,171,0});
        for(String effect:new String[]{"None","Pulse","Blink","Rainbow","Candle","Random"}){
            for(long elapsed=0;elapsed<10000;elapsed+=61){
                for(int c:LedMath.frame(effect,elapsed,2000,new int[]{255,190,80}))assert c>=0&&c<=255;
            }
        }
        // The 19 ported rich effects: fresh instance per name (matching how
        // RockchipLedPlugin.configure() creates one), ticked across enough
        // elapsed time to cover every state-machine transition and a couple
        // of full periods for the slower ones (Sunrise/Sunset at 300s,
        // Wake-Up Alarm's one-shot 600s ramp), checking every channel stays
        // in range throughout.
        for(Map.Entry<String,java.util.function.Supplier<LedRichEffect>> entry:LedEffectRegistry.RICH_EFFECTS.entrySet()){
            LedRichEffect rich=entry.getValue().get();
            for(long elapsed=0;elapsed<650_000;elapsed+=61){
                for(int c:rich.tick(elapsed,new int[]{255,190,80})){
                    assert c>=0&&c<=255:entry.getKey()+" produced out-of-range channel "+c+" at "+elapsed+"ms";
                }
            }
        }
        // The fade level: linear over a full swing, and a reversal keeps that rate from where it is.
        LedFade ramp=new LedFade();
        assert ramp.level(0)==0;
        ramp.toward(true,1000,0);
        assert ramp.level(0)==0&&ramp.level(250)==0.25&&ramp.level(1000)==1&&ramp.level(9000)==1;
        ramp.toward(true,1000,10_000);assert ramp.level(10_000)==1:"heading to the same level must not restart";
        ramp.toward(false,1000,10_000);assert ramp.level(10_500)==0.5;
        ramp.toward(true,1000,10_500);assert ramp.level(10_750)==0.75&&ramp.level(11_000)==1;
        ramp.toward(false,1000,20_000);ramp.toward(false,1000,20_500);assert ramp.level(20_500)==0.5;
        ramp.toward(true,0,30_000);assert ramp.level(30_000)==1:"no duration switches at once";
        ramp.toward(false,1000,40_000);ramp.jump(false);assert ramp.level(40_000)==0;
        assert LedTransport.Root.quote("a'b").equals("'a'\\''b'");
        Host host=new Host();RockchipLedPlugin plugin=new RockchipLedPlugin();
        plugin.start(host,defaults());waitFor(() -> host.state!=null);
        assert host.status.startsWith("Simulation");assert host.state.get("on").equals(false);
        Map<String,Object> command=new HashMap<>();command.put("on",true);command.put("brightness",0.3);
        command.put("red",1.0);command.put("green",0.0);command.put("blue",0.0);command.put("effect","Pulse");
        plugin.onEvent("light.panel",command);waitFor(() -> host.saved!=null);
        assert host.saved.get("color").equals("#FF0000");assert ((Number)host.saved.get("brightness")).intValue()==30;
        assert host.saved.get("effect").equals("Pulse");assert host.state.get("on").equals(true);
        host.saved=null;plugin.execute("off",Collections.emptyMap());waitFor(() -> host.saved!=null);
        assert host.saved.get("power").equals(false);
        Map<String,Object> settings=defaults();settings.put("exposeLight",false);plugin.configure(settings);waitFor(() -> host.state==null);
        plugin.stop();int count=host.changes.get();Thread.sleep(150);assert host.changes.get()==count;
        // requireDevice's deferral exemption. A host that cannot hand over a
        // native library path (no SDK 1 support, wrong ABI, missing file)
        // leaves the plugin unable to probe, so "is /dev/ledjni there?" has
        // no answer and start() must NOT refuse -- it falls through to
        // detect() and reports the way it always did. Without the catch in
        // requireDevice this start throws UnsupportedOperationException out
        // of the SDK's default nativeLibraryPath and the plugin becomes
        // unenableable everywhere, including on panels whose LED works.
        Host bare=new Host();RockchipLedPlugin deferred=new RockchipLedPlugin();
        Map<String,Object> real=defaults();real.put("simulation",false);real.put("exposeLight",false);
        deferred.start(bare,real);
        waitFor(() -> !bare.status.isEmpty());
        deferred.stop();
        System.out.println("PASS: a host without a native library path defers to detect() instead of blocking enable ("+bare.status+")");
        // An LED that cannot be reached stays listed with no state, so Home
        // Assistant shows the entity unknown instead of deleting it.
        Host unreachable=new Host();RockchipLedPlugin unknown=new RockchipLedPlugin();
        Map<String,Object> exposed=defaults();exposed.put("simulation",false);
        unknown.start(unreachable,exposed);
        waitFor(() -> unreachable.listed);
        assert unreachable.state==null;assert !unreachable.status.isEmpty();
        unknown.stop();
        // A KS host from before stateless lights rejects the null state: fall back to removing it.
        Host older=new Host();older.rejectsNullState=true;RockchipLedPlugin legacy=new RockchipLedPlugin();
        legacy.start(older,exposed);
        waitFor(() -> !older.status.isEmpty() && older.changes.get()>1);
        assert !older.listed;
        legacy.stop();
        System.out.println("PASS: an unreachable LED stays listed with no state, and an older host gets it removed");
        // The root-fallback exemption. With allowRoot armed, requireDevice
        // must return before it touches the native library at all: the root
        // helper may reach a node this process cannot, and probing here
        // would block the host's enable call behind a root-manager prompt.
        // Asserted by the absence of a throw on a host that cannot supply a
        // library path -- reaching the load would be the bug.
        Host rooted=new Host();RockchipLedPlugin viaRoot=new RockchipLedPlugin();
        Map<String,Object> rootSettings=defaults();
        rootSettings.put("simulation",false);rootSettings.put("allowRoot",true);rootSettings.put("exposeLight",false);
        viaRoot.start(rooted,rootSettings);
        viaRoot.stop();
        System.out.println("PASS: root fallback defers the probe to detect() rather than refusing the enable");
        // Fading through the plugin. Full white at full brightness and drive puts a fade on 0..255.
        Map<String,Object> fading=defaults();fading.put("fade",true);fading.put("fadeTime",600);
        fading.put("color","#FFFFFF");fading.put("brightness",100);fading.put("maxDrive",255);
        Host fadeHost=new Host();RockchipLedPlugin fader=new RockchipLedPlugin();
        fader.start(fadeHost,fading);waitFor(() -> fadeHost.state!=null);
        Map<String,Object> on=new HashMap<>();on.put("on",true);
        long rising=System.nanoTime();fader.onEvent("light.panel",on);
        List<Integer> rise=follow(fader,255);
        long risen=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-rising);
        assert ramps(rise,1):"turning on from Home Assistant should fade in: "+rise;
        assert risen>=500:"a 600 ms fade finished in "+risen+" ms";
        fader.execute("off",Collections.emptyMap());
        List<Integer> fall=follow(fader,0);
        assert ramps(fall,-1):"Turn LED off should fade out: "+fall;
        fading.put("fade",false);fader.configure(fading);follow(fader,0);
        fader.onEvent("light.panel",on);
        List<Integer> snap=follow(fader,255);
        assert instant(snap):"with fading off the LED should switch at once: "+snap;
        fader.stop();
        // Starting the plugin with the LED on lights it at once rather than fading in.
        fading.put("fade",true);fading.put("power",true);
        Host litHost=new Host();RockchipLedPlugin lit=new RockchipLedPlugin();
        lit.start(litHost,fading);waitFor(() -> litHost.state!=null);
        List<Integer> start=follow(lit,255);
        assert instant(start):"the plugin should not fade in on start: "+start;
        lit.stop();
        System.out.println("PASS: fading on and off from Home Assistant and Turn LED off, reversal at a steady rate, instant with fading off and on plugin start");
        for(Thread thread:Thread.getAllStackTraces().keySet())assert !thread.isAlive()||!thread.getName().equals("rockchip-led");
        System.out.println("PASS: channel limits, color math, 19 rich effects, 24-effect entity cap, root argument quoting, simulation, HA commands, settings persistence, entity removal and clean worker shutdown.");
    }
}
