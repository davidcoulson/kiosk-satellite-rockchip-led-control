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
        /** The published fade switch and number, null while not listed. */
        volatile Boolean fade;
        volatile Double fadeTime;
        final AtomicInteger fadeUpdates=new AtomicInteger();
        /** Acts like a KS host from before 2026.11.14, whose PluginHost has no number methods at all. */
        boolean noNumbers;
        public void publishSwitch(String key,String name,boolean value){
            assert key.equals("fade")&&!name.isEmpty();fade=value;fadeUpdates.incrementAndGet();
        }
        public void removeSwitch(String key){assert key.equals("fade");fade=null;fadeUpdates.incrementAndGet();}
        public void publishNumber(String key,String name,Map<String,Object> metadata,Double value){
            if(noNumbers)throw new NoSuchMethodError("publishNumber");
            assert key.equals("fade_time")&&!name.isEmpty();
            // PluginEntities.kt rejects any other field and a value outside the range.
            assert Arrays.asList("min","max","step","unit","mode").containsAll(metadata.keySet());
            assert ((Number)metadata.get("max")).intValue()==2000:"the number should share the setting's range";
            assert value>=((Number)metadata.get("min")).doubleValue()&&value<=((Number)metadata.get("max")).doubleValue();
            assert Arrays.asList("auto","slider","box").contains(metadata.get("mode"));
            fadeTime=value;
        }
        public void removeNumber(String key){
            if(noNumbers)throw new NoSuchMethodError("removeNumber");
            assert key.equals("fade_time");fadeTime=null;
        }
    }
    private static Map<String,Object> defaults(){
        Map<String,Object> s=new HashMap<>();
        s.put("power",false);s.put("color","#00A8FF");s.put("brightness",50);s.put("effect","None");s.put("period",2000);
        s.put("fade",false);s.put("fadeTime",500);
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
        LedFade busy=new LedFade();assert !busy.active(0);
        busy.toward(true,1000,0);assert busy.active(0)&&busy.active(999)&&!busy.active(1000);
        busy.toward(false,0,2000);assert !busy.active(2000):"an instant switch is not a fade in progress";
        // Dithering: whole levels either side of the exact value that average out to it, starting
        // where rounding would, and plain rounding below level 2.
        for(double exact:new double[]{2,2.1,4.94,7.5,14.9,15}){
            LedDither dither=new LedDither();int sum=0;
            for(int i=0;i<1000;i++){
                int level=dither.levels(new double[]{exact,0,0})[0];sum+=level;
                assert level==Math.floor(exact)||level==Math.ceil(exact):exact+" gave "+level;
                if(i==0)assert level==Math.round(exact):exact+" started at "+level;
            }
            assert Math.abs(sum/1000.0-exact)<0.002:exact+" averaged "+sum/1000.0;
        }
        LedDither low=new LedDither();
        for(int i=0;i<100;i++)assert Arrays.equals(low.levels(new double[]{1.9,1.4,0.4}),new int[]{2,1,0});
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
        // The default drive has 16 levels, so rounding alone changes the output 15 times over a fade.
        // Dithering at the fast fade interval changes it far more often, then takes the last levels once each.
        Map<String,Object> coarse=defaults();coarse.put("fade",true);coarse.put("fadeTime",1000);coarse.put("power",true);
        coarse.put("color","#FFFFFF");coarse.put("brightness",100);
        Host coarseHost=new Host();RockchipLedPlugin stepped=new RockchipLedPlugin();
        stepped.start(coarseHost,coarse);waitFor(() -> coarseHost.state!=null);follow(stepped,15);
        stepped.execute("off",Collections.emptyMap());
        List<Integer> dithered=follow(stepped,0);
        assert dithered.size()>25:"a fade at drive 15 should dither: "+dithered;
        assert dithered.indexOf(1)==dithered.size()-2:"the end of a fade should not flicker: "+dithered;
        // With the fade over, the output holds still again.
        stepped.onEvent("light.panel",on);follow(stepped,15);Thread.sleep(300);
        LedTransport.Simulation held=(LedTransport.Simulation)stepped.transport();int[] steady=held.output;
        Thread.sleep(150);assert held.output==steady&&steady[0]==15:"a steady LED should not be rewritten";
        stepped.stop();
        System.out.println("PASS: a fade at drive 15 dithers between levels, ends in single steps and then holds still");
        System.out.println("PASS: fading on and off from Home Assistant and Turn LED off, reversal at a steady rate, instant with fading off and on plugin start");
        // A fade-out starts from what the effect shows, whichever way the LED is turned off, and turning
        // it back on part-way continues from there. Pulse starts near dark, so restarting it is a big drop.
        Map<String,Object> pulsing=defaults();pulsing.put("fade",true);pulsing.put("fadeTime",600);pulsing.put("power",true);
        pulsing.put("color","#FFFFFF");pulsing.put("brightness",100);pulsing.put("maxDrive",255);
        pulsing.put("effect","Pulse");pulsing.put("period",2000);
        Map<String,Object> pulsingOff=new HashMap<>(pulsing);pulsingOff.put("power",false);
        Map<String,Object> off=Collections.<String,Object>singletonMap("on",false);
        for(String way:new String[]{"Home Assistant","the settings page","Turn LED off"}){
            Host pulseHost=new Host();RockchipLedPlugin pulse=new RockchipLedPlugin();
            pulse.start(pulseHost,pulsing);waitFor(() -> pulseHost.state!=null);
            LedTransport.Simulation led=(LedTransport.Simulation)pulse.transport();
            waitFor(() -> led.output[0]>=220);
            if(way.equals("Home Assistant"))pulse.onEvent("light.panel",off);
            else if(way.equals("the settings page"))pulse.configure(pulsingOff);
            else pulse.execute("off",Collections.emptyMap());
            waitFor(() -> led.output[0]<180);int first=led.output[0];
            assert first>90:"turning off from "+way+" should fade from the effect's brightness, not drop to "+first;
            if(way.equals("Home Assistant"))pulse.onEvent("light.panel",on);else pulse.configure(pulsing);
            int lowest=255;
            for(long end=System.nanoTime()+300_000_000L;System.nanoTime()<end;Thread.sleep(5))lowest=Math.min(lowest,led.output[0]);
            assert lowest>60:"turning back on after "+way+" should continue from there, not drop to "+lowest;
            pulse.stop();
        }
        // Turned off while it cannot be reached, the LED stays dark when access comes back.
        for(boolean button:new boolean[]{true,false}){
            Map<String,Object> reachable=defaults();reachable.put("fade",true);reachable.put("power",true);
            reachable.put("color","#FFFFFF");reachable.put("brightness",100);reachable.put("maxDrive",255);
            Host lostHost=new Host();RockchipLedPlugin lost=new RockchipLedPlugin();
            lost.start(lostHost,reachable);waitFor(() -> lostHost.state!=null);follow(lost,255);
            if(button){
                // An effect the plugin does not know closes the LED, as a failed write does.
                lost.onEvent("light.panel",Collections.<String,Object>singletonMap("effect","Unknown"));
                waitFor(() -> lost.transport()==null&&lostHost.state==null);
                lost.execute("off",Collections.emptyMap());waitFor(() -> lostHost.saved!=null);
                lost.execute("detect",Collections.emptyMap());
            }else{
                Map<String,Object> gone=new HashMap<>(reachable);gone.put("simulation",false);
                lost.configure(gone);waitFor(() -> lost.transport()==null&&lostHost.state==null);
                reachable.put("power",false);lost.configure(reachable);
            }
            waitFor(() -> lost.transport()!=null);
            LedTransport.Simulation led=(LedTransport.Simulation)lost.transport();
            for(long end=System.nanoTime()+200_000_000L;System.nanoTime()<end;Thread.sleep(5))
                assert led.output[0]==0:"an LED turned off while unreachable should stay dark, not show "+led.output[0];
            lost.stop();
        }
        System.out.println("PASS: a fade continues from what the effect shows, and an LED turned off while unreachable stays dark");
        // The fade settings as a Home Assistant switch and number.
        Map<String,Object> shared=defaults();shared.put("color","#FFFFFF");shared.put("brightness",100);shared.put("maxDrive",255);
        Host haHost=new Host();RockchipLedPlugin ha=new RockchipLedPlugin();
        ha.start(haHost,shared);waitFor(() -> haHost.fadeTime!=null);
        assert !haHost.fade&&haHost.fadeTime==500;
        ha.onEvent("switch.fade",on);waitFor(() -> haHost.saved!=null);
        assert haHost.fade&&haHost.saved.get("fade").equals(true)&&haHost.saved.get("power").equals(false);
        for(double[] sent:new double[][]{{640,600},{100,100},{2000,2000},{149,100},{600,600}}){
            haHost.saved=null;ha.onEvent("number.fade_time",Collections.<String,Object>singletonMap("value",sent[0]));
            waitFor(() -> haHost.saved!=null);
            assert haHost.fadeTime==sent[1]&&((Number)haHost.saved.get("fadeTime")).doubleValue()==sent[1]:sent[0]+" became "+haHost.fadeTime;
        }
        // Light commands leave the fade entities alone, and the light now fades by what was just set.
        int updates=haHost.fadeUpdates.get();
        ha.onEvent("light.panel",on);List<Integer> chosen=follow(ha,255);
        assert ramps(chosen,1):"a fade turned on from Home Assistant should apply: "+chosen;
        // Turning fading off part-way through a fade ends it at once.
        haHost.saved=null;ha.execute("off",Collections.emptyMap());waitFor(() -> haHost.saved!=null);
        assert haHost.fadeUpdates.get()==updates:"light commands should not publish unchanged fade settings";
        ha.onEvent("switch.fade",Collections.<String,Object>singletonMap("on",false));
        LedTransport.Simulation dark=(LedTransport.Simulation)ha.transport();
        long cut=System.nanoTime();waitFor(() -> dark.output[0]==0);
        assert TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-cut)<300:"turning fading off should end the fade";
        // The settings page reaches Home Assistant too, and Expose to Home Assistant covers all three.
        shared.put("fade",true);shared.put("fadeTime",1500);ha.configure(shared);
        waitFor(() -> haHost.fadeTime==1500);assert haHost.fade;
        shared.put("exposeLight",false);ha.configure(shared);
        waitFor(() -> haHost.fade==null&&haHost.fadeTime==null);
        ha.stop();
        // Before 2026.11.14 the number is missing, and nothing else is.
        Host old=new Host();old.noNumbers=true;RockchipLedPlugin without=new RockchipLedPlugin();
        without.start(old,defaults());waitFor(() -> old.fade!=null);
        without.onEvent("switch.fade",on);waitFor(() -> old.saved!=null);
        assert old.fade&&old.fadeTime==null&&old.state!=null&&without.transport()!=null:"an older host should keep the light";
        assert old.status.startsWith("Simulation"):old.status;
        without.stop();
        System.out.println("PASS: fade settings as a Home Assistant switch and number, in step with the settings page, and an older host without numbers");
        // A ported effect chosen in Home Assistant animates instead of showing the solid color.
        Map<String,Object> solid=defaults();solid.put("power",true);solid.put("color","#FFFFFF");solid.put("brightness",100);solid.put("maxDrive",255);
        Host effectHost=new Host();RockchipLedPlugin picked=new RockchipLedPlugin();
        picked.start(effectHost,solid);waitFor(() -> effectHost.state!=null);follow(picked,255);
        picked.onEvent("light.panel",Collections.<String,Object>singletonMap("effect","Heartbeat Pulse"));
        LedTransport.Simulation beat=(LedTransport.Simulation)picked.transport();Set<Integer> shown=new HashSet<>();
        for(long end=System.nanoTime()+1_500_000_000L;System.nanoTime()<end;Thread.sleep(10))shown.add(beat.output[0]);
        assert shown.size()>3:"Heartbeat Pulse from Home Assistant should animate, showed "+shown;
        picked.stop();
        System.out.println("PASS: a ported effect chosen in Home Assistant animates");
        for(Thread thread:Thread.getAllStackTraces().keySet())assert !thread.isAlive()||!thread.getName().equals("rockchip-led");
        System.out.println("PASS: channel limits, color math, 19 rich effects, 24-effect entity cap, root argument quoting, simulation, HA commands, settings persistence, entity removal and clean worker shutdown.");
    }
}
