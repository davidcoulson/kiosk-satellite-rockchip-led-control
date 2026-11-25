// SPDX-License-Identifier: Apache-2.0
package me.jxl.kiosk.plugins.rockchip;

import java.util.*;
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
        s.put("exposeLight",true);s.put("maxDrive",15);s.put("allowRoot",false);s.put("simulation",true);return s;
    }
    private interface Condition{boolean done();}
    private static void waitFor(Condition condition)throws Exception{
        long end=System.nanoTime()+2_000_000_000L;
        while(!condition.done() && System.nanoTime()<end)Thread.sleep(10);
        if(!condition.done())throw new AssertionError("Timed out");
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
        assert LedTransport.Root.quote("a'b").equals("'a'\\''b'");
        // adwdev LEDs are on/off per colour: hue survives as the nearest mix.
        assert Arrays.equals(LedMath.binary(0,0,0),new int[]{0,0,0});
        assert Arrays.equals(LedMath.binary(0,5,8),new int[]{0,1,1});   // #00A8FF at 50%, drive 15: cyan
        assert Arrays.equals(LedMath.binary(15,0,0),new int[]{1,0,0});
        assert Arrays.equals(LedMath.binary(15,7,0),new int[]{1,0,0});   // just under half drops out
        assert Arrays.equals(LedMath.binary(1,1,1),new int[]{1,1,1});    // dim white is still white
        for(int r=0;r<=15;r++)for(int g=0;g<=15;g++)for(int b=0;b<=15;b++){
            int[] on=LedMath.binary(r,g,b);
            for(int c:on)assert c==0||c==1;
            assert (r|g|b)==0 || on[0]+on[1]+on[2]>0:"a lit frame must light something";
        }
        // Channel order: letter i is the colour sent to output i.
        int[] logical={10,20,30};
        assert Arrays.equals(LedMath.reorder(logical,"RGB"),new int[]{10,20,30});
        assert Arrays.equals(LedMath.reorder(logical,"GRB"),new int[]{20,10,30});  // issue #2: red and green swapped
        assert Arrays.equals(LedMath.reorder(logical,"RBG"),new int[]{10,30,20});
        assert Arrays.equals(LedMath.reorder(logical,"GBR"),new int[]{20,30,10});
        assert Arrays.equals(LedMath.reorder(logical,"BRG"),new int[]{30,10,20});
        assert Arrays.equals(LedMath.reorder(logical,"BGR"),new int[]{30,20,10});
        assert Arrays.equals(LedMath.reorder(logical,null),logical):"older installs have no order setting";
        assert Arrays.equals(LedMath.reorder(logical,"XYZ"),logical);
        Set<String> outputs=new HashSet<>();
        for(String order:LedMath.ORDERS){
            int[] out=LedMath.reorder(logical,order);
            int[] sorted=out.clone();Arrays.sort(sorted);
            assert Arrays.equals(sorted,logical):order+" must be a permutation";
            outputs.add(Arrays.toString(out));
        }
        assert outputs.size()==6;
        LedTransport.BinaryLevels levels=new LedTransport.BinaryLevels();
        assert Arrays.equals(levels.next(0,5,8),new int[]{0,1,1});
        assert levels.next(0,6,9)==null:"an unchanged on/off state is not rewritten";
        assert levels.result(-13)==-13;
        assert levels.next(0,6,9)!=null:"a failed write is retried";
        levels.reset();assert levels.next(0,6,9)!=null;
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
        for(Thread thread:Thread.getAllStackTraces().keySet())assert !thread.isAlive()||!thread.getName().equals("rockchip-led");
        System.out.println("PASS: channel limits, color math, 19 rich effects, 24-effect entity cap, root argument quoting, simulation, HA commands, settings persistence, entity removal and clean worker shutdown.");
    }
}
