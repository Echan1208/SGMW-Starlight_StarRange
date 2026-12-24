package com.sgmwstarlight.starrange;

import java.io.*;
import java.time.*;
import java.util.TimeZone;

public class RangeTest {
    private static final long T = Instant.parse("2026-12-17T04:00:00Z").toEpochMilli();
    private static final double O = 10000.0625;
    private static int checks = 0;
    private static void ok(boolean b, String reason) {
        if (!b) throw new AssertionError(reason);
        checks++;
    }
    private static void same(double a, double b) {
        ok(Math.abs(a-b) <= 1e-5, a+" != "+b);
    }
    private static Sample row(double seconds, double km, double soc) {
        Sample s = new Sample();
        s.odo = O + km;
        s.soc = s.rawSoc = soc;
        s.time = T + Math.round(seconds*1000);
        s.gear = 10; s.chargeState = s.chargeLamp = s.cc = 0;
        return s;
    }
    private static void push(RangeModel m, Sample s) {
        if (!m.accept(s)) throw new AssertionError("Rejected " + s.time + " " + s.odo + " " + s.soc);
    }
    private static byte[] save(RangeModel m) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        m.write(new DataOutputStream(b));
        return b.toByteArray();
    }
    private static RangeModel restore(byte[] b) throws Exception {
        return RangeModel.read(new DataInputStream(new ByteArrayInputStream(b)));
    }
    private static void gauge() throws Exception {
        RangeModel m = new RangeModel();
        push(m, row(0,0,46));
        same(m.remainingKm(),174.8);
        ok(new Reading(m).remaining.equals("175"), "rounded partial first reading");
        ok(!m.hasCharge && Double.isNaN(m.average()), "don't invent history");
        push(m, row(60,0,45));
        same(m.remainingKm(),171);
        push(m, row(120,1,45));
        same(m.remainingKm(),170);
        push(m, row(240,3.8,44));
        same(m.remainingKm(),167.2); // no double counting
        same(m.dailyKm,3.8); same(m.sinceKm,3.8);
        RangeModel reboot = restore(save(m));
        same(reboot.remainingKm(),167.2);
        push(reboot, row(301,4.8,44));
        same(reboot.remainingKm(),166.2);
        same(reboot.sinceKm,4.8);
        ok(!m.accept(row(241,4,150)), "reject SOC sentinel");
        ok(!m.accept(row(241,4,0)), "reject sudden bus drop");
        ok(!m.accept(row(241,1,44)), "reject odometer reversal");
        ok(!m.accept(row(241,1000,44)), "reject odometer jump");
        ok(!m.accept(row(241,Double.NaN,44)), "reject NaN");
        same(m.sinceKm,3.8);
        push(m,row(14400,150,0)); same(m.remainingKm(),0);
        byte[] current = save(m);
        byte[] previous = java.util.Arrays.copyOf(current, current.length-77-16);
        previous[3] = 3;
        same(restore(previous).remainingKm(),0);
        previous[3] = 2;
        same(restore(java.util.Arrays.copyOf(previous,previous.length-24)).remainingKm(),0);
        previous[3] = 1;
        same(restore(java.util.Arrays.copyOf(previous,previous.length-40)).remainingKm(),0);
        try { restore(new byte[]{1,2,3}); throw new AssertionError("truncated"); }
        catch (IOException expected) { checks++; }
    }
    private static void day() {
        RangeModel m = new RangeModel();
        push(m,row(0,0,80));
        push(m,row(43199.5,160,40));
        same(m.dailyKm,160);
        push(m,row(43200.5,160.02,40));
        same(m.dailyKm,0.01); same(m.sinceKm,160.02);
        push(m,row(43260.5,161.02,40));
        same(m.dailyKm,1.01);
        push(m,row(150000,161.02,40));
        same(m.dailyKm,0); same(m.sinceKm,161.02);
    }
    private static void learning() throws Exception {
        RangeModel m = new RangeModel();
        push(m,row(0,0,100)); same(m.remainingKm(),380);
        push(m,row(7200,160,50));
        ok(m.fullKm()<380 && m.fullKm()>320, "provisional full range");
        same(m.learnedKm,380);
        push(m,row(14400,288,10));
        same(m.fullKm(),341);
        Sample s = row(14410,288,10); s.chargeState = 3; s.kw = -55;
        push(m,s);
        ok(m.charging && m.cycles==1, "fast charge");
        same(m.sinceKm,288);
        same(m.learnedKm,341); same(m.dailyKm,288);
        m = restore(save(m));
        s = row(15000,288,64); s.chargeState=3; push(m,s);
        same(m.remainingKm(),218.24); same(m.cycles,1);
        same(m.sinceKm,288);
        s = row(16200,288,100); s.chargeState=2; push(m,s);
        same(m.sinceKm,0); same(m.dailyKm,288); same(m.remainingKm(),341);
        ok(m.hasCharge && !m.charging, "completed");
        s = row(16201,288.01,100); s.chargeState=2; push(m,s);
        same(m.sinceKm,0.01);
        push(m,row(34200,648,10));
        s=row(34201,648,10); s.chargeState=1; push(m,s);
        same(m.cycles,2); same(m.learnedKm,341*0.65+400*0.35);
        s=row(34300,648,11); s.chargeLamp=1; push(m,s);
        ok(m.charging,"lamp means still charging");
        s=row(34400,648,12); s.cc=2; push(m,s);
        ok(m.charging,"connector confirmed charging");
        push(m,row(34401,648,12));
        same(m.sinceKm,0); same(m.dailyKm,648);
        push(m,row(34501,650,11));
        same(m.sinceKm,2);
        s=row(34502,650,11); s.chargeState=1; push(m,s);
        push(m,row(35501,650,21));
        same(m.sinceKm,0); same(m.cycles,2);
    }
    private static void parked() throws Exception {
        RangeModel m = new RangeModel();
        push(m,row(0,0,70));
        push(m,row(3600,50,55));
        Sample recovery = row(3660,51,57);
        recovery.gear=12; recovery.kw=-18; push(m,recovery);
        same(m.sinceKm,51);
        push(m,row(3690,51,57));
        push(m,row(4290,51,58)); same(m.sinceKm,51);
        m=restore(save(m));
        push(m,row(14290,51,90)); // charge during sleep
        same(m.sinceKm,0); same(m.dailyKm,51); same(m.cycles,0); same(m.remainingKm(),342);
        push(m,row(14400,52,90)); same(m.sinceKm,1);
        Sample cable=row(14470,52,90); cable.cc=1; push(m,cable); same(m.sinceKm,1);
    }
    private static void energy() throws Exception {
        RangeModel m = new RangeModel();
        for (int i=0; i<=3600; i++) {
            Sample s=row(i,i/60.0,100-i/240); s.kw = 9; s.gear=12;
            push(m,s);
            if (i==120) ok(Double.isNaN(m.average()),"no early samples");
            if (i==180) same(m.average(),15);
        }
        same(m.energy.distance(),50); same(m.average(),15);
        same(m.history.distance(),60); same(m.history.average(),15);
        same(restore(save(m)).average(),15);
        for (int i=3601; i<=3660; i++) {
            Sample s=row(i,i/60.0,85); s.kw=-9; s.gear=12; push(m,s);
        }
        same(m.average(),(49*0.15-59*9.0/3600)/50*100);
        same(m.history.average(),(60*0.15-59*9.0/3600)/61*100);
        double before=m.average();
        Sample plug=row(3661,61,85); plug.chargeState=1; plug.kw=-10; push(m,plug);
        push(m,row(7200,61,92)); same(m.average(),before);
        RecentEnergy window = new RecentEnergy();
        window.add(50,5); window.add(0.5,0.15);
        same(window.distance(),50); same(window.average(),10.2);
        window.add(50,10); same(window.average(),20);
        window.add(3,Double.NaN);
        ok(Double.isNaN(window.average()),"no misleading zeros on missing data");
        window.add(3,0.45);
        same(window.average(),15); same(window.measuredDistance(),3);
        RangeModel counters = new RangeModel();
        for (int i=0;i<=6;i++) {
            Sample s=row(30*i,0.5*i,80); s.discharge=0.1*i; s.recovery=0.02*i;
            push(counters,s);
        }
        same(counters.average(),16);
    }
    private static Sample measured(double seconds, double km, double soc, double kwh) {
        Sample s = row(seconds,km,soc);
        s.availableKwh=kwh;
        s.ratedKwh=54.6;
        s.instrumentKm=228/45.0*soc; // CLTC, 75% of it is 380 km per full pack
        return s;
    }
    private static void dynamic() throws Exception {
        RangeModel m=new RangeModel();
        Sample live = measured(0,0,45,22.4);
        push(m,live);
        same(m.remainingKm(),171);
        Reading first=new Reading(m);
        ok(first.distance(true).equals("228") && first.distance(false).equals("171"),"read the cluster signal");
        ok(Double.isNaN(m.lastFullKwh),"don't extrapolate full capacity from partial SOC");
        double prior=100*(22.4/0.45)/380;
        same(m.priorRate(),prior); same(m.rate(),prior);
        same(m.fullKm(),380); same(m.energyWeight(),1);
        m.energy.add(3,0.45);
        same(m.rate(),prior+0.03*(15-prior));
        same(m.energyKm(),100*22.4/m.rate());
        same(m.remainingKm(),171); // Updating a target alone cannot debit range.
        m.energy.add(27,4.05);
        same(m.rate(),prior+0.30*(15-prior));
        double baseline=171;
        same(m.remainingKm(),baseline);
        for(int i=1;i<60;i++)push(m,measured(i,0,45,22.4));
        same(m.remainingKm(),baseline);
        same(restore(save(m)).remainingKm(),baseline);
        m.energy.add(50,10);
        same(m.rate(),prior+0.5*(20-prior));
        same(m.energyKm(),100*22.4/m.rate());
        same(m.remainingKm(),baseline);
        push(m,measured(60,0.01,45,22.4));
        ok(m.remainingKm()<baseline-0.01 && baseline-m.remainingKm()<=0.02501,
                "higher recent consumption steers range by at most 2.5 km per km");
        push(m,measured(61,0.02,45,22.3));
        same(m.energyKm(),100*22.3/m.rate());
        push(m,measured(62,0.02,45,0)); same(m.energyWeight(),0);
        push(m,measured(63,0.02,45,100)); same(m.energyWeight(),0);
        push(m,measured(64,0.02,45,Double.NaN)); same(m.energyWeight(),0);
        push(m,row(65,0.02,45)); ok(new Reading(m).distance(true).equals("—"),"no fake CLTC");
        double beforeCoast=m.remainingKm();
        m.energy.add(50,-0.3); push(m,measured(66,0.02,45,22.4));
        same(m.rate(),0.8*m.priorRate()); // a net descent is bounded, never infinite range
        same(m.remainingKm(),beforeCoast);
        Sample charging=measured(67,0.02,45,22.4);charging.chargeState=1;push(m,charging);
        Sample full=measured(7500,0.02,100,52.1); full.chargeState=2; push(m,full);
        same(m.lastFullKwh,52.1);
        same(restore(save(m)).lastFullKwh,52.1);
        push(m,measured(17000,250,0,0));
        same(m.remainingKm(),0);
        ok(Reading.message(true).equals("将显示车辆仪表屏续航里程"),"CLTC feedback");
        ok(Reading.message(false).equals("将根据车辆实时状态显示预估续航里程"),"estimate feedback");
    }

    // Same odometer and SOC trajectory, different net battery use. No deep cycles.
    private static RangeModel trip(double rate, boolean full) {
        RangeModel m = new RangeModel();
        for (int i=0;i<=60;i++) {
            Sample s=measured(60*i,i,100-i/3.8,52-i*rate/100);
            if (i==0 && full) s.chargeState=2;
            s.gear=12; s.discharge=i*(rate+2)/100; s.recovery=i*0.02;
            push(m,s);
            if (i==9) {
                ok(Double.isNaN(m.history.average()),"no long-term rate from 9 km");
                ok(Math.abs(m.fullKm()-380)<0.03*380,"early trips move the 380 km prior only slightly");
            }
        }
        same(m.history.average(),rate);
        same(m.history.distance(),60);
        same(m.cycles,0);
        return m;
    }

    // Expected blended kWh/100km: the prior fades from 50 km to 0 as distance is learned.
    private static double blend(double prior, double longRate, double longKm, double recent, double share) {
        double priorKm=Math.max(0,50-longKm);
        double base=(priorKm*prior+longKm*longRate)/(priorKm+longKm);
        return base+share*(Math.max(0.6*base,Math.min(1.6*base,recent))-base);
    }

    private static void longTerm() throws Exception {
        RangeModel low=trip(12,true), high=trip(18,true), provisional=trip(12,false);
        same(low.fullKm(),5200/blend(5200/380.0,12,60,12,0.5));
        same(high.fullKm(),5200/blend(5200/380.0,18,60,18,0.5));
        ok(provisional.fullKm()>380 && Double.isNaN(provisional.lastFullKwh),"low use raises range before any full charge");
        ok(high.fullKm()<380 && low.fullKm()>380,"both sides of 380");
        ok(low.remainingKm()>high.remainingKm(),"remaining tracks consumption");
        double result=low.fullKm();
        low=restore(save(low));
        same(low.fullKm(),result); same(low.history.distance(),60);
        for (int i=1;i<=120;i++) {
            Sample idle=measured(3600+i,60,100-60/3.8,44.8); idle.kw=1; push(low,idle);
        }
        same(low.history.average(),12); same(low.fullKm(),result);
        Sample plug=measured(3721,60,85,44.8); plug.chargeState=1; plug.kw=-45;
        push(low,plug); ok(new Reading(low).charging,"pulse on charge");
        plug=measured(3722,60,85,44.8); plug.chargeState=1; plug.kw=-40; push(low,plug);
        Sample full=measured(5200,60,100,52); full.chargeState=2; push(low,full);
        ok(!new Reading(low).charging,"pulse stops on finish");
        same(low.history.distance(),60); same(low.history.average(),12);
        same(low.remainingKm(),result); same(low.remainingKm(),low.fullKm());
        same(low.energyKm(),low.fullKm()); same(low.cycles,0);
        push(low,measured(5260,61,100,52)); // missing power and counters
        // The target is unchanged here, so a tenth of the 1 km gap comes back.
        ok(low.remainingKm()<=result-0.9+1e-9 && low.remainingKm()>=result-2.5-1e-9,
                "an unmeasured km debits about its distance, correction at most 1.5 km");
        same(low.history.distance(),60);
        Sample baseline=measured(5270,61,99,51.9);
        baseline.discharge=baseline.recovery=0; push(low,baseline);
        for(int i=1;i<=30;i++) {
            Sample s=measured(5270+60*i,61+i,99-i/3.8,51.9-i*0.20);
            s.discharge=i*0.20; s.recovery=0; push(low,s);
        }
        same(low.history.distance(),90); same(low.history.average(),100*(7.2+6)/90);
        ok(low.fullKm()<result,"higher use on a later trip brings full range down");
        plug=measured(7100,91,91,46); plug.chargeState=3; push(low,plug);
        push(low,measured(8000,91,95,49));
        same(low.lastFullKwh,52); same(low.history.distance(),90);
        same(restore(save(low)).history.average(),low.history.average());

        // An older app stores only the recent window. Import once and preserve a full reading.
        byte[] newFile=save(high);
        byte[] old=java.util.Arrays.copyOf(newFile,newFile.length-77-16); old[3]=3;
        RangeModel migrated=restore(old);
        same(migrated.history.distance(),50); same(migrated.history.average(),18);
        same(migrated.lastFullKwh,52); same(migrated.sinceKm,60);
        same(restore(save(migrated)).history.distance(),50);
        try { restore(java.util.Arrays.copyOf(newFile,newFile.length-17)); throw new AssertionError("truncated history"); }
        catch (IOException expected) { checks++; }
        // Only the appended starting value is cut: the statistics must survive.
        same(restore(java.util.Arrays.copyOf(newFile,newFile.length-1)).history.distance(),60);

        EnergyHistory history=new EnergyHistory();
        history.add(1000,130,false); history.add(0,2,true);
        same(history.average(),13);
        history.add(0,0.02,false); history.add(1,0.11,false);
        same(history.average(),13);
        history.add(0,10,false); history.chargeBoundary(); history.add(1,0.13,false);
        same(history.average(),13);
        history.add(1,Double.NaN,false); same(history.distance(),1002);
        history.add(100,20,false);
        same(history.average(),100*150.0/1100);
        history.capacity(54.6,52); history.capacity(54.6,50);
        same(history.fullKwh(),51.5); same(history.evidence(),1000);
        history.add(100,-300,false);
        ok(Double.isNaN(history.average()) && history.evidence()==0,"implausible history is not evidence");
        System.out.printf("60 km, 52 kWh, 12 vs 18 kWh/100km: %.2f vs %.2f km (before 380)%n",result,high.fullKm());
    }

    private static void barVisibility() {
        long[] clock = {1000};
        BarVisibility v = new BarVisibility(() -> clock[0]);
        v.enabled=true;
        v.detailsAllowed=BarVisibility.canExpand(false,1,1,0);
        ok(!v.gauge() && !v.card(),"no flash before first insets");
        v.systemBar=true;
        ok(v.gauge() && v.card(),"normal launcher");
        v.detailsAllowed=BarVisibility.canExpand(false,0,1,0);
        ok(v.gauge() && !v.card(),"360 mini view leaves status icons visible");
        ok(v.passTouchesThrough(),"side mode keeps existing AVM touch behavior");
        v.systemBar=false;
        ok(!v.gauge() && !v.card(),"fullscreen 360 hides both");
        v.systemBar=true;
        ok(v.gauge() && !v.card(),"return to 360 mini view with AVM still on");
        v.detailsAllowed=BarVisibility.canExpand(true,1,1,0);
        ok(v.gauge() && !v.card(),"reverse with visible system bar");
        v.detailsAllowed=BarVisibility.canExpand(false,1,0,0);
        ok(v.gauge() && !v.card(),"gear transition cannot hide gauge");
        v.detailsAllowed=BarVisibility.canExpand(false,1,1,1);
        ok(v.gauge() && !v.card(),"parking assist only suppresses details");
        v.detailsAllowed=BarVisibility.canExpand(false,1,1,0);
        ok(v.gauge() && v.card(),"camera closed");
        v.systemBar=false;
        ok(!v.gauge() && !v.card(),"fullscreen media");
        v.enabled=false;
        v.systemBar=true;
        ok(!v.gauge() && !v.card(),"display off or no overlay permission");
        v.enabled=true;
        ok(v.gauge() && v.card(),"display on");
        ok(v.left(false)==444 && v.left(true)==642,"beside voice respects driving indicator");
        v.cover=true;
        v.voice=BarVisibility.voice(-1,1,0);
        ok(!v.overVoice() && v.gauge() && v.left(false)==444,"no wake data, keep voice reachable");
        v.voice=BarVisibility.voice(0,1,0);
        ok(v.overVoice() && v.gauge() && v.card(),"idle voice visible");
        ok(v.left(true)==124 && v.left(false)==124,"position fixed over the 300 px voice pill");
        v.voice=BarVisibility.voice(1,1,0);
        ok(!v.gauge() && !v.card(),"wake even when normal pill is still visible");
        v.systemBar=false;
        v.voice=BarVisibility.voice(0,1,0);
        ok(!v.gauge() && !v.card(),"do not return in full screen");
        v.systemBar=true;
        v.yielding=true;
        ok(!v.gauge() && !v.card(),"voice window return animation");
        v.yielding=false;
        ok(v.gauge() && v.card(),"restore after voice");
        v.voice=BarVisibility.voice(0,1,1);
        ok(!v.gauge() && !v.card(),"yield to system card");
        v.voice=BarVisibility.voice(0,0,0);
        ok(!v.gauge(),"do not appear while original window is absent");
        v.voice=BarVisibility.voice(1,0,1);
        ok(v.voice==BarVisibility.Voice.AWAKE && !v.gauge(),"wake takes precedence over card handoff");
        v.cover=false;
        ok(v.gauge() && v.card() && v.left(false)==444,"original mode remains independent");
        v.cover=true;
        v.voice=BarVisibility.voice(0,1,0);
        v.detailsAllowed=false;
        ok(v.gauge() && !v.card(),"small AVM still leaves only the pill");
        ok(!v.passTouchesThrough(),"AVM must not dim a cover or activate the hidden voice control");
        v.voice=BarVisibility.Voice.UNKNOWN;
        ok(v.passTouchesThrough() && v.left(false)==444,"missing voice state falls back to side position");
        v.voice=BarVisibility.Voice.IDLE;
        ok(!v.passTouchesThrough() && v.left(false)==124,"restored cover stays opaque during AVM");
        v.enabled=false;
        ok(!v.gauge() && !v.card(),"never re-enable widget after wake");

        v.enabled=v.detailsAllowed=true;
        ok(v.setCalling(true) && !v.gauge() && !v.card(),"call hides both immediately");
        ok(v.callWait()==10000,"ten second call preview");
        clock[0]+=5000;
        v.voice=BarVisibility.voice(0,0,1);
        ok(!v.setCalling(true) && v.callWait()==5000,"repeated call sample keeps deadline");
        v.cover=false;
        ok(v.gauge() && v.card() && v.left(false)==444,"side placement not affected");
        v.cover=true;
        clock[0]+=4999;
        ok(!v.gauge() && v.callWait()==1,"still hidden before ten seconds");
        clock[0]++;
        ok(v.gauge() && v.card() && v.left(true)==124,"return over ongoing phone card at ten seconds");
        clock[0]+=60000;
        ok(!v.setCalling(true) && v.gauge() && v.callWait()==0,"long call never repeats");
        v.voice=BarVisibility.Voice.AWAKE;
        ok(!v.gauge() && !v.card(),"voice beats long call");
        v.voice=BarVisibility.Voice.OCCUPIED;
        v.systemBar=false;
        ok(!v.gauge(),"fullscreen beats long call");
        v.systemBar=true;
        ok(v.setCalling(false) && !v.gauge(),"ordinary system card remains protected");
        v.voice=BarVisibility.Voice.IDLE;
        ok(v.gauge() && v.setCalling(true) && !v.gauge(),"next call gets a new preview");
        clock[0]+=500;
        ok(v.setCalling(false) && v.gauge() && v.callWait()==0,"short call releases early");
        ok(v.setCalling(true) && v.callWait()==10000,"new call replaces cancelled deadline");
        v.voice=BarVisibility.Voice.AWAKE;
        clock[0]+=10000;
        ok(!v.gauge() && v.callWait()==0,"wake stays on screen at timeout");
        v.voice=BarVisibility.Voice.IDLE;
        ok(v.gauge() && v.setCalling(false) && v.gauge(),"end of wake and call");
        v.sidebar=true;
        v.voice=BarVisibility.Voice.AWAKE;
        v.detailsAllowed=true;
        ok(!v.gauge() && !v.card(),"wait for navigation bar");
        v.leftInset=88;
        ok(v.gauge() && v.card() && !v.overVoice(),"sidebar is independent of voice");
        v.detailsAllowed=BarVisibility.canExpand(false,0,1,0);
        ok(v.gauge() && !v.card(),"mini AVM retains sidebar without card");
        v.systemBar=false;
        ok(v.gauge() && !v.card(),"status bar alone cannot hide rail during mini AVM");
        v.detailsAllowed=true;
        ok(v.gauge() && v.card(),"sidebar independent of status bar");
        v.leftInset=0;
        ok(!v.gauge() && !v.card(),"fullscreen hides both bars");
        v.systemBar=true;
        ok(!v.gauge() && !v.card(),"status bar cannot bring back the hidden sidebar");
        v.leftInset=88;
        ok(v.gauge() && v.card(),"restore with the left bar");
        v.enabled=false;
        ok(!v.gauge(),"widget disabled hides sidebar");
    }

    private static Sample monthRow(long time, double km, double kw) {
        Sample s=row(0,km,60);
        s.time=time; s.kw=kw; s.gear=12;
        return s;
    }

    private static void monthly() throws Exception {
        long midnight=Instant.parse("2026-12-31T16:00:00Z").toEpochMilli();
        RangeModel m=new RangeModel();
        push(m,monthRow(midnight-3000,0,36));
        ok(m.month==202612 && !m.monthMeasured,"no phantom first reading");
        push(m,monthRow(midnight-1000,0.06,36));
        same(m.monthlyKm,0.06); same(m.monthlyKwh,0.02);
        push(m,monthRow(midnight+1000,0.12,36));
        ok(m.month==202701 && m.monthMeasured,"year and month roll together");
        same(m.dailyKm,0.03);same(m.monthlyKm,0.03);same(m.monthlyKwh,0.01);
        same(m.sinceKm,0.12);
        push(m,monthRow(midnight+2000,0.15,-36));
        push(m,monthRow(midnight+3000,0.18,-18));
        same(m.monthlyKm,0.09);same(m.monthlyKwh,0.0025);
        Sample plug=monthRow(midnight+4000,0.18,-50);plug.chargeState=3;
        push(m,plug);plug.time+=4000;push(m,plug);
        same(m.monthlyKwh,0.0025);
        Sample end=monthRow(midnight+9000,0.18,18);end.chargeState=2;push(m,end);
        same(m.monthlyKwh,0.0025);same(m.monthlyKm,0.09);same(m.sinceKm,0);
        push(m,monthRow(midnight+11000,0.18,18));
        same(m.monthlyKwh,0.0125);
        m=restore(save(m));same(m.monthlyKwh,0.0125);same(m.monthlyKm,0.09);
        push(m,monthRow(midnight+86400000+2000,25.18,16));
        same(m.dailyKm,0);same(m.monthlyKm,25.09);same(m.monthlyKwh,0.0125);
        push(m,monthRow(Instant.parse("2027-02-01T00:00:00Z").toEpochMilli(),45.18,10));
        same(m.monthlyKm,0);same(m.monthlyKwh,0);
        ok(!m.monthMeasured && m.month==202702,"unknown energy during overnight gap");
        Sample june=monthRow(Instant.parse("2027-06-27T10:00:00Z").toEpochMilli(),50,10);
        june.discharge=8;june.recovery=2;push(m,june);
        Sample counters=monthRow(june.time+30000,50.5,10);
        counters.discharge=8.12;counters.recovery=2.02;push(m,counters);
        same(m.monthlyKm,0.5);same(m.monthlyKwh,0.10);
        Reading r=new Reading(m);
        ok(r.used.equals("0.1")&&r.monthly.equals("0.5"),"month display");
        ok(r.odometer.equals("10,050.6"),"vehicle odometer");
        byte[] current=save(m);
        byte[] v4=java.util.Arrays.copyOf(current,current.length-37-16); v4[3]=4;
        RangeModel partial=restore(v4);
        same(partial.monthlyKm,m.dailyKm);
        ok(!partial.monthMeasured,"old energy spanning months is not inherited");
        RangeModel old=trip(12,true);
        current=save(old);
        v4=java.util.Arrays.copyOf(current,current.length-37-16); v4[3]=4;
        RangeModel sameMonth=restore(v4);
        same(sameMonth.monthlyKm,60);same(sameMonth.history.distance(),60);
        ok(!sameMonth.monthMeasured,"do not extrapolate truncated energy window");
        RangeModel shortTrip=new RangeModel();
        for(int i=0;i<=360;i++)push(shortTrip,monthRow(T+i*1000,i/60.0,9));
        current=save(shortTrip);
        v4=java.util.Arrays.copyOf(current,current.length-37-16);v4[3]=4;
        RangeModel migrated=restore(v4);
        same(migrated.monthlyKm,6);same(migrated.monthlyKwh,0.90);
        same(restore(save(migrated)).monthlyKwh,0.90);
        long feb=Instant.parse("2028-02-29T16:00:00Z").toEpochMilli();
        RangeModel leap=new RangeModel();
        push(leap,monthRow(feb-1500,0,18)); push(leap,monthRow(feb+500,0.04,18));
        same(leap.monthlyKm,0.01);same(leap.monthlyKwh,0.0025);
    }

    private static void regeneration() throws Exception {
        RangeModel m=new RangeModel();
        // 4 km of ordinary driving, then a descent with steady displayed SOC
        // and no change to the coarse BMS kWh field. No counters on this run.
        for(int i=0;i<=240;i++) {
            Sample s=measured(i,i/60.0,60,30); s.gear=12; s.kw=9; push(m,s);
        }
        same(m.average(),15); same(m.monthlyKwh,0.60);
        double start=m.remainingKm(), previous=start, previousAvg=m.average(), startRate=m.rate();
        for(int i=241;i<=601;i++) {
            Sample s=measured(i,i/60.0,60,30);
            s.gear=12; s.kw=-9; s.chargeLamp=1;
            push(m,s);
            if(m.charging || m.remainingKm()+1e-8<previous || m.average()>=previousAvg)
                throw new AssertionError("regeneration lost at "+i+" s");
            previous=m.remainingKm(); previousAvg=m.average();
        }
        double gain=m.remainingKm()-start;
        ok(gain>=0.9*100/startRate-1e-6 && gain<=0.9*100/m.rate()+1e-6 && m.rate()<startRate,
                "0.9 kWh recovered credits range at the blended rate");
        same(m.monthlyKwh,-0.30);
        same(m.sinceKm,601/60.0); same(m.history.distance(),m.sinceKm);
        same(m.average(),-30/(601/60.0));
        ok(!m.hasCharge && m.cycles==0,"downhill is not a plug-in");
        // Net regen counts as 60% of the base rate, weighted by the 10 km window.
        same(m.rate(),m.priorRate()*(1-0.4*0.5*m.energy.measuredDistance()/50));
        ok(new Reading(m).avg.equals("-3.0"),"net-negative recent consumption stays visible");
        double peak=m.remainingKm(), rate=m.average();
        Sample plug=measured(602,m.sinceKm,60,30); plug.gear=10;plug.cc=2;plug.kw=-40;
        push(m,plug); plug.time+=30000;push(m,plug);
        same(m.average(),rate); same(m.monthlyKwh,-0.30);
        ok(m.charging && Double.isNaN(m.flow.recovered),"no external energy credited");
        Sample end=measured(640,601/60.0,62,31);end.chargeState=2;push(m,end);
        same(m.sinceKm,0); same(m.average(),rate);
        System.out.printf("6 km net descent: %.2f -> %.2f km, recent 15.00 -> %.2f kWh/100km%n",start,peak,rate);

        // Recaptured energy reported on two different clocks. A 0.1 kWh
        // counter pulse can precede or follow the signed sample by seconds.
        for(int variant=0;variant<5;variant++) {
            RangeModel r=new RangeModel();
            for(int i=0;i<=480;i++) {
                Sample s=measured(0,i/120.0,60,30);s.time+=500L*i; s.gear=12;
                s.kw=variant==1 ? 0 : variant==2 ? Double.NaN : -9;
                if(variant!=0) {
                    s.discharge=0;
                    s.recovery=variant==4 ? Math.ceil(i/80.0)*0.1 : (i/80)*0.1;
                }
                push(r,s);
            }
            same(r.monthlyKwh,-0.6);
            ok(r.remainingKm()>228,"meter and/or signed current recover range");
            same(r.average(),-15);
            double regen=r.remainingKm()-228, prior=r.priorRate();
            ok(regen>=0.6*100/prior-1e-6 && regen<=0.6*100/(0.8*prior)+1e-6,"recovered kWh at blended rate");
            same(restore(save(r)).monthlyKwh,r.monthlyKwh);
        }
        RangeModel lag=new RangeModel();
        for(int i=0;i<=40;i++) {
            Sample s=measured(i,i/60.0,65,32);s.gear=12;s.kw=-9;
            s.discharge=4;s.recovery=1.1;push(lag,s);
        }
        same(lag.monthlyKwh,-0.10);
        lag=restore(save(lag));
        Sample tick=measured(41,41/60.0,65,32);tick.gear=12;tick.kw=0;
        tick.discharge=4;tick.recovery=1.2;push(lag,tick);
        same(lag.monthlyKwh,-0.10);
        tick.time+=1000;tick.discharge=tick.recovery=0;push(lag,tick);
        same(lag.monthlyKwh,-0.10);
        tick.time+=1000;tick.recovery=100;push(lag,tick);
        same(lag.monthlyKwh,-0.10);
        tick.time+=1000;tick.soc=tick.rawSoc=66; tick.odo+=0.02;tick.kw=-10;push(lag,tick);
        ok(!lag.hasCharge && lag.sinceKm>0.69,"SOC rise in motion preserves charge trip");
    }

    private static void highSoc(RangeModel m) {
        long start=m.lastTime+1000;
        double km=m.lastOdo;
        double initial=0, maxStep=0;
        for(int i=0;i<=1800;i++) {
            Sample s=measured(0,0,100-i/180,49.7-0.1*(i/36));
            s.time=start+1000L*i; s.odo=km+i/60.0; s.rawSoc=100-i/180.0;
            s.gear=12; s.kw=10;
            double prev=m.remainingKm();
            push(m,s);
            if(i==0) initial=m.remainingKm();
            else maxStep=Math.max(maxStep, Math.abs(prev-m.remainingKm()));
            if(i==180) {
                double drop=initial-m.remainingKm();
                ok(drop>1 && drop<5,"no 100% to 99% range cliff");
                System.out.printf("First 3 km: %.2f -> %.2f km, worst 1s step %.3f km%n",
                        initial,m.remainingKm(),maxStep);
            }
        }
        ok(maxStep<0.15,"bounded corrections over the first ten SOC steps");
        // 5 kWh over 30 km, at lower use than the stored 20-26 kWh/100km: the
        // target rises, so the shown value falls by less than the distance.
        ok(initial-m.remainingKm()>15 && initial-m.remainingKm()<55,"30 km trip response");
        ok(m.remainingKm()<=m.energyKm(),"a falling rate never overshoots the energy target");
    }

    private static void upgrade() throws Exception {
        RangeModel old=new RangeModel();
        old.energy.add(38.516,9.889);
        old.history.add(38.516,7.97,false);
        Sample s=measured(0,0,100,49.7); s.chargeState=1;push(old,s);
        byte[] v6=save(old);
        byte[] v5=java.util.Arrays.copyOf(v6,v6.length-16-16);v5[3]=5;
        RangeModel state=restore(v5);
        same(state.average(),old.average()); same(state.fullKm(),old.fullKm());
        same(state.monthlyKm,old.monthlyKm);same(state.remainingKm(),old.remainingKm());
        highSoc(state);
    }

    // A hybrid like the one in the report: CLTC 81 km at 59%, about 137 km full.
    private static Sample hybrid(double seconds,double km,double soc,double cltc,double kwh,double rated) {
        Sample s=row(seconds,km,soc);
        s.instrumentKm=cltc; s.availableKwh=kwh; s.ratedKwh=rated; s.factoryAvg=11.3;
        return s;
    }

    private static void firstLaunch() throws Exception {
        double[][] packs={{12.1,20.5},{24.4,41.3},{Double.NaN,41.3},{12.1,Double.NaN},{Double.NaN,Double.NaN}};
        for(double[] pack:packs) {
            RangeModel m=new RangeModel();
            push(m,hybrid(0,0,59,81,pack[0],pack[1]));
            same(m.remainingKm(),0.75*81); same(m.fullKm(),0.75*8100/59);
            ok(new Reading(m).remaining.equals("61"),"hybrid starts at 75% of CLTC");
            same(m.average(),11.3); // still displayed, never mixed into the range
            for(int i=1;i<=30;i++)push(m,hybrid(i,0,59,81,pack[0],pack[1]));
            same(m.remainingKm(),0.75*81);
            m=restore(save(m)); push(m,hybrid(40,0,59,81,pack[0],pack[1]));
            same(m.initialKm,0.75*8100/59); same(m.remainingKm(),0.75*81);
            // Later cluster readings do not move the starting value taken at 59%.
            push(m,hybrid(60,1,58,60,pack[0]-0.2,pack[1])); same(m.initialKm,0.75*8100/59);
            ok(m.remainingKm()<0.75*81 && m.remainingKm()>57,"range falls normally from there");
        }
        // A 70 km pack stays below the old 100 km minimum, also after a restart.
        RangeModel small=new RangeModel();
        push(small,hybrid(0,0,100,70,9,9.5)); same(small.remainingKm(),52.5); same(small.fullKm(),52.5);
        small=restore(save(small)); same(small.remainingKm(),52.5); same(small.learnedKm,52.5);

        // This car: 219 km at 43% is about the 380 km used so far.
        RangeModel ev=new RangeModel();
        push(ev,hybrid(0,0,43,219,21.8,54.6)); same(ev.remainingKm(),164.25);
        ok(Math.abs(ev.initialKm-380)<3,"the EV keeps nearly the same starting value");

        // CLTC missing or still 0 while the bus starts, then valid.
        RangeModel late=new RangeModel();
        push(late,hybrid(0,0,59,Double.NaN,12.1,20.5)); same(late.remainingKm(),224.2);
        push(late,hybrid(1,0,59,0,12.1,20.5)); same(late.remainingKm(),224.2);
        push(late,hybrid(2,0.01,59,81,12.1,20.5)); same(late.remainingKm(),0.75*81);

        // First launch near the hybrid's reserve, then a charge gives a better value.
        RangeModel reserve=new RangeModel();
        push(reserve,hybrid(0,0,18,4,3.7,20.5)); same(reserve.remainingKm(),3);
        Sample plug=hybrid(60,0,40,45,8.2,20.5); plug.chargeState=1; push(reserve,plug);
        same(reserve.initialKm,0.75*4500/40);
        plug=hybrid(120,0,80,110,16.4,20.5); plug.chargeState=1; push(reserve,plug);
        same(reserve.initialKm,0.75*11000/80); same(reserve.remainingKm(),82.5);
        plug=hybrid(180,0,100,200,20.5,20.5); plug.chargeState=2; push(reserve,plug);
        same(reserve.initialKm,0.75*11000/80); // settled above 50%
        RangeModel empty=new RangeModel();
        push(empty,hybrid(0,0,15,0,3,20.5)); same(empty.remainingKm(),0);
        same(restore(save(empty)).initialKm,20);

        // Learning is unchanged: the starting value fades over 50 km.
        RangeModel learn=new RangeModel();
        push(learn,hybrid(0,0,59,81,12.1,20.5));
        double prior=learn.priorRate();
        learn.history.add(20,20*0.16,false); same(learn.rate(),(30*prior+20*16)/50);
        learn.history.add(30,30*0.16,false); same(learn.rate(),16);

        // Upgrade from the public v0.1.0, whose file ends before the new fields.
        RangeModel old=new RangeModel();
        push(old,hybrid(0,0,59,Double.NaN,12.1,20.5));
        byte[] full=save(old), v010=java.util.Arrays.copyOf(full,full.length-16);
        RangeModel upgraded=restore(v010); same(upgraded.remainingKm(),224.2);
        push(upgraded,hybrid(60,0,59,81,12.1,20.5)); same(upgraded.remainingKm(),0.75*81);

        // The owner's car has learned more than 50 km: nothing may change.
        RangeModel car=carState(); full=save(car);
        RangeModel after=restore(java.util.Arrays.copyOf(full,full.length-16));
        for(int i=1;i<=600;i++) {
            // A very different CLTC reading must not matter to the upgraded one.
            Sample x=measured(60+i,i/60.0,87-i/300,44.3-0.2*i/60.0), y=measured(60+i,i/60.0,87-i/300,44.3-0.2*i/60.0);
            x.gear=y.gear=12; x.kw=y.kw=12; y.instrumentKm=120;
            push(car,x); push(after,y);
            if(i==1||i==600) {
                same(after.rate(),car.rate()); same(after.fullKm(),car.fullKm()); same(after.remainingKm(),car.remainingKm());
            }
        }
        same(after.initialKm,0.75*12000/87);
        System.out.printf("Hybrid 81 km CLTC at 59%%: v0.1.0 showed 224 km, now %.1f km%n",0.75*81);
    }

    private static void setEstimate(RangeModel m, double km) throws Exception {
        java.lang.reflect.Field f=RangeModel.class.getDeclaredField("estimate");
        f.setAccessible(true); f.setDouble(m,km);
    }

    // A car in winter: 87%, 44.3 kWh left, last full 50.8 kWh, 115.6 km
    // learned at 19.7 and the last 50 km at 20.16 kWh/100km. 1.7.1 showed 302 km.
    private static RangeModel carState() throws Exception {
        RangeModel m=new RangeModel();
        Sample full=measured(0,0,100,50.8); full.chargeState=2; push(m,full);
        m.history.add(115.6,115.6*0.197,false);
        m.energy.add(50,50*0.2016);
        push(m,measured(60,0,87,44.3));
        return m;
    }

    private static void energyDomain() throws Exception {
        RangeModel car=carState();
        double prior=100*50.8/380;
        same(car.priorKm(),0); // 115.6 km learned, the 380 km guess no longer counts
        double expected=19.7+0.5*(20.16-19.7);
        same(car.rate(),expected);
        same(car.energyKm(),87*50.8/expected); // precise SOC, not the BMS 44.3 kWh
        same(car.fullKm(),100*50.8/expected);
        ok(car.energyKm()>215 && car.energyKm()<230,"about 44.3 kWh at ~20 kWh/100km");

        // The guess fades linearly: 50 km of weight new, 30 km after 20 km learned.
        RangeModel young=new RangeModel();
        Sample fill=measured(0,0,100,50.8); fill.chargeState=2; push(young,fill);
        same(young.priorKm(),50); same(young.rate(),100*50.8/380);
        young.history.add(20,20*0.20,false);
        same(young.priorKm(),30);
        same(young.rate(),(30*100*50.8/380+20*20)/50);
        young.history.add(30,30*0.20,false);
        same(young.priorKm(),0); same(young.rate(),20);

        // An installed 1.7.1 stores the old 302 km estimate in the same layout.
        setEstimate(car,302.5);
        byte[] v6=save(car); ok(v6[3]==6,"1.8.0 writes the 1.7.x format");
        RangeModel parked=restore(v6);
        same(parked.remainingKm(),302.5);
        push(parked,measured(120,0,87,44.3));
        same(parked.remainingKm(),car.energyKm()); // realigned once, while parked
        RangeModel moving=restore(v6);
        Sample go=measured(121,0.01,87,44.3); go.gear=12; go.kw=10; push(moving,go);
        ok(moving.remainingKm()<302.5 && moving.remainingKm()>302.5-0.03,"no jump while driving after upgrade");
        double before=moving.remainingKm();
        for(int i=1;i<=600;i++) {
            // 10 km at 20 kWh/100km, 1 s steps at 60 km/h
            Sample s=measured(121+i,0.01+i/60.0,87-i/100,44.3-0.2*i/60.0);
            s.gear=12; s.kw=12; push(moving,s);
        }
        double fell=before-moving.remainingKm();
        double debit=2.0*100/moving.rate(); // 2 kWh over 10 km
        ok(fell>debit+10 && fell<=debit+15+0.1,"an overestimate closes by up to 1.5 km per km on top of the debit");

        // P with the heater on: real energy, but not per-kilometre consumption.
        RangeModel wait=carState();
        double recent=wait.average(), longRate=wait.history.average(), month=wait.monthlyKwh;
        for(int i=1;i<=1800;i++) {
            Sample s=measured(60+i,0,87,44.3-1.5*i/1800.0); s.kw=3;
            s.rawSoc=87-1.5/0.508*i/1800; s.soc=Math.ceil(s.rawSoc); push(wait,s);
        }
        same(wait.average(),recent); same(wait.history.average(),longRate);
        same(wait.monthlyKwh-month,3*1799/3600.0); // month total still includes parked use
        ok(Math.abs(wait.remainingKm()-wait.energyKm())<0.1
                && Math.abs(wait.remainingKwh()-(0.87*50.8-1.5))<1e-6,"parked use lowers range through remaining energy");

        // Near empty, an overestimate closes at up to 1 km per km on top of the debit.
        RangeModel low=carState();
        push(low,measured(120,0,12,6.1));
        setEstimate(low,45);
        double target=low.energyKm();
        for(int i=1;i<=300;i++) {
            Sample s=measured(120+i,i/60.0,12,6.1-0.2*i/60.0); s.gear=12; s.kw=12; push(low,s);
        }
        // 13 km too high closes by a tenth per km driven, here not limited by the cap.
        double gap=low.remainingKm()-low.energyKm();
        ok(gap>0 && gap<(45-target)*0.65,"low SOC overestimate shrinks quickly");
        System.out.printf("Winter car: the old model showed 302.5 km, now %.1f km (full %.1f km, %.2f kWh/100km)%n",
                car.energyKm(),car.fullKm(),car.rate());
    }

    // Road test: evening drive, night outdoors at about 0 C, morning drive.
    // seconds, km, gear, SOC, precise SOC, BMS available kWh, net kWh since the previous row
    private static final double[][] ROAD = {
            {0,0.000,10,86.0,86.0,43.80,0.0000},
            {371,0.000,12,86.0,86.0,43.80,0.0350},
            {592,1.000,12,86.0,85.5,43.30,0.2236},
            {758,2.000,12,86.0,85.2,43.30,0.1560},
            {820,3.000,12,85.0,84.8,43.20,0.2160},
            {997,4.000,12,85.0,84.6,43.20,0.0862},
            {1056,4.250,10,85.0,84.5,43.20,0.0247},
            {48242,4.250,13,84.0,83.7,40.70,0.4421},
            {48330,4.781,10,84.0,83.4,40.30,0.1423},
            {48448,4.781,12,84.0,83.2,40.30,0.0704},
            {48555,5.781,12,83.0,82.5,39.80,0.3386},
            {48629,6.781,12,83.0,82.2,39.80,0.1324},
            {48815,7.781,12,82.0,81.8,39.80,0.1973},
            {48948,8.281,10,82.0,81.7,39.80,0.0603}};

    private static RangeModel roadState() throws Exception {
        RangeModel m=new RangeModel();
        Sample full=measured(-7200,0,100,53.4); full.chargeState=2; push(m,full);
        Sample plug=measured(-7000,0,99,52); plug.chargeState=1; push(m,plug);
        full=measured(-6000,0,100,50.8); full.chargeState=2; push(m,full);
        m.history.add(115.609,115.609*0.1970,false);
        m.energy.add(50,50*0.2034);
        return m;
    }

    private static void coldNight() throws Exception {
        RangeModel m=roadState();
        same(m.lastFullKwh,50.8); same(m.capacityKwh(),50.8); // not the smoothed 52.75
        double[] prev=ROAD[0];
        Sample s=measured(prev[0],prev[1],prev[3],prev[5]); s.rawSoc=prev[4]; push(m,s);
        setEstimate(m,m.energyKm());
        double start=m.remainingKm(), used=0, worst=0, oldWorst=0, last=start, step=0, evening=0;
        for(int k=1;k<ROAD.length;k++) {
            double[] row=ROAD[k];
            // Parked rows may span a night: put their energy in the last ten minutes.
            double from=Math.max(prev[0],row[0]-600), span=row[0]-from;
            if(from>prev[0]) { s=measured(from,prev[1],prev[3],prev[5]); s.rawSoc=prev[4]; push(m,s); }
            boolean moving=row[1]>prev[1];
            int n=(int)span;
            for(int i=1;i<=n;i++) {
                double f=(double)i/n, raw=prev[4]+f*(row[4]-prev[4]);
                s=measured(from+i,prev[1]+f*(row[1]-prev[1]),Math.ceil(raw-0.05),row[5]);
                s.rawSoc=raw; s.gear=moving?12:10; s.kw=row[6]*3600/span;
                push(m,s);
                step=Math.max(step,Math.abs(m.remainingKm()-last)); last=m.remainingKm();
            }
            used+=row[6];
            worst=Math.max(worst,Math.abs(m.remainingKm()-m.energyKm()));
            oldWorst=Math.max(oldWorst,Math.abs(m.remainingKm()-100*row[5]/m.rate()));
            if(k==5) evening=m.energyKm();
            if(k==6) ok(evening-m.energyKm()<5,"0.44 kWh overnight, not 13 km: "+(evening-m.energyKm()));
            prev=row;
        }
        same(m.remainingKwh(),50.8*81.7/100);
        ok(Math.abs(used-50.8*(86-81.7)/100)<0.08,"precise SOC matches measured use");
        ok(worst<2.5,"shown value stays with its target: "+worst);
        ok(step<0.2,"no jump: "+step);
        double morning=m.energyKm(), shown=m.remainingKm();
        // Warm garage: the BMS value recovers by 2.2 kWh, range must not move.
        s=measured(prev[0]+41000,prev[1],82,42.0); s.rawSoc=81.7; push(m,s);
        same(m.energyKm(),morning); ok(Math.abs(m.remainingKm()-shown)<0.01,"warm-up adds no range");
        System.out.printf("Road test: %.1f -> %.1f km, target %.1f (BMS energy gave %.1f), worst gap %.2f vs %.2f km%n",
                start,shown,morning,100*39.8/m.rate(),worst,oldWorst);

        // Near empty in the cold a lower BMS value counts: not at 30%, half at 22.5%, fully from 15%.
        RangeModel cold=roadState();
        double[][] guard={{40,17,40*0.508},{30,13,30*0.508},{22,9,22*0.508-8/15.0*(22*0.508-9)},{15,5.5,5.5},{8,2,2}};
        int t=0;
        for(double[] g:guard) {
            push(cold,measured(++t*1000,0,g[0],g[1])); same(cold.remainingKwh(),g[2]);
        }
        // A higher BMS value never adds range, a missing one falls back to SOC.
        push(cold,measured(++t*1000,0,8,6)); same(cold.remainingKwh(),8*0.508);
        push(cold,measured(++t*1000,0,8,Double.NaN)); same(cold.remainingKwh(),8*0.508);
        // A missing or contradicting precise SOC falls back to the instrument.
        s=measured(++t*1000,0,60,30); s.rawSoc=Double.NaN; push(cold,s); same(cold.remainingKwh(),60*0.508);
        s=measured(++t*1000,0,60,30); s.rawSoc=20; push(cold,s); same(cold.remainingKwh(),60*0.508);
    }

    // Feed the model and the journey together, as the service does.
    private static final class Car {
        RangeModel m=new RangeModel(); Journey j=new Journey();
        double t, km, kwh=50.8; int gear=10, boot=7; long asleep=1000000; Sample last;
        void push(double seconds, double speed, double kw) {
            t+=seconds; km+=speed*seconds/3600; kwh-=kw*seconds/3600;
            Sample s=measured(t,km,Math.min(100,Math.ceil(100*kwh/50.8-1e-9)),kwh);
            s.rawSoc=Math.min(100,100*kwh/50.8); s.gear=gear; s.kw=kw; s.speed=speed; s.instrumentKm=5.1*s.soc;
            RangeTest.push(m,s); j.power(boot,asleep); j.record(s,m); last=s;
        }
        void off(double hours) { t+=hours*3600; asleep+=(long)(hours*3600000)-2000; } // car off, head unit suspended
        void run(int seconds, double speed, double kw) { for(int i=0;i<seconds;i++) push(1,speed,kw); }
        void reload() throws Exception {
            m=restore(save(m));
            ByteArrayOutputStream b=new ByteArrayOutputStream(); j.write(new DataOutputStream(b));
            j=Journey.read(new DataInputStream(new ByteArrayInputStream(b.toByteArray())));
        }
        void charge(double toKwh) {
            for(int i=0;i<3;i++) {
                t+=600; kwh+=(toKwh-kwh)/(3-i);
                Sample s=measured(t,km,Math.min(100,Math.round(100*kwh/50.8)),kwh);
                s.rawSoc=Math.min(100,100*kwh/50.8); s.chargeState=1; s.kw=-30; s.instrumentKm=5.1*s.soc;
                RangeTest.push(m,s); j.power(boot,asleep); j.record(s,m);
            }
        }
    }
    private static void near(double a, double b, double by, String what) {
        ok(Math.abs(a-b)<=by,what+": "+a+" vs "+b);
    }

    private static void journeys() throws Exception {
        Car c=new Car();
        c.run(60,0,0.5);
        ok(!c.j.snapshot(c.m).trip.present,"no trip before D or R");
        near(c.j.auxKw,0.5,0.01,"aux power learned in P");
        c.gear=14; c.run(10,3,2);                  // reversing out starts the trip
        long start=c.j.trip.start;
        ok(start==c.last.time-9000,"trip starts at R");
        c.gear=12; c.run(60,0,2);                  // red light, 2 kW heater
        c.run(600,60,12);                          // 10 km
        c.run(60,60,-20);                          // regeneration, 1 km
        Journey.Part p=c.j.snapshot(c.m).trip;
        double km=(10*3+660*60)/3600.0, net=(10*2+60*2+600*12-60*20)/3600.0;
        near(p.km,km,0.02,"trip distance"); near(p.duration/1000.0,729,1.01,"trip duration");
        near(p.rate,100*net/km,0.2,"trip consumption, regeneration deducted");
        near(p.regen,60*20/3600.0,0.01,"regeneration"); near(p.aux,2*730/3600.0,0.04,"aux estimate");
        near(p.drive+p.aux-p.regen,net,0.01,"breakdown adds up to the net use");
        near(c.j.since.km,c.m.sinceKm,1e-6,"since-charge distance matches the model");
        near(p.cltcKm,(0.5*60/3600+net)/50.8*510-0.5*60/3600/50.8*510,0.7,"CLTC range used");

        // Creeping and launching below 1 km/h read as speed 0 while the motor draws power.
        Car creep=new Car(); creep.run(60,0,0.35); creep.gear=12;
        for(int i=0;i<40;i++) { creep.run(2,0,6); creep.run(3,2,3); }
        for(int i=0;i<20;i++) { creep.run(20,0,0.35); creep.run(1,0,9); creep.run(20,40,8); }
        near(creep.j.auxKw,0.35,0.01,"motor power at speed 0 is not taken for devices");

        // Gear changes, stops in P and an app restart on the way all stay in one trip.
        double km1=c.j.trip.km;
        for(int i=0;i<5;i++) { c.gear=14; c.run(5,3,2); c.gear=10; c.run(4,0,0.5); c.gear=13; c.run(2,0,0.5); c.gear=12; c.run(5,5,3); }
        ok(c.j.trip.start==start && c.j.trip.km>km1,"repeated shifting continues the trip");
        double rate=c.j.trip.rate(), parkedBefore=c.j.trip.park; c.gear=10; c.run(1,0,1.2); rate=c.j.trip.rate(); km1=c.j.trip.km;
        c.run(3600,0,1.2); c.reload(); c.run(5,0,1.2);
        near(c.j.trip.park-parkedBefore,1.2,0.01,"an hour in P counts as parked use of the trip");
        same(c.j.trip.rate(),rate); same(c.j.trip.km,km1);
        near((c.j.trip.end-c.j.trip.start)/1000.0,(c.last.time-start)/1000.0,0.1,"total time includes stops");
        c.gear=12; c.run(60,60,9);
        ok(c.j.trip.start==start,"D after a long stop with the car on is still this trip");
        // Charging with the car on is no trip end either, and its energy is not range used.
        double used=c.j.snapshot(c.m).trip.cltcKm;
        c.gear=10; c.run(2,0,0.4); c.charge(50.8); c.run(2,0,0.4);
        ok(c.j.trip.start==start,"charging keeps the trip"); near(c.j.snapshot(c.m).trip.cltcKm,used,0.6,"charged energy is not used range");
        // Switching off clears the trip as soon as the car is on again. Then D starts the next.
        c.gear=12; c.run(30,60,9); c.gear=10; c.run(5,0,0.4);
        c.off(0.1); c.run(5,0,0.4);
        ok(!c.j.snapshot(c.m).trip.present && c.j.since.km>0.4,"power off clears the trip only");
        c.gear=13; c.run(2,0,0.4); ok(c.j.trip.start==0,"N alone does not start a trip");
        c.gear=14; c.run(1,3,2); ok(c.j.trip.start==c.last.time,"R starts the next trip");
        c.gear=12; c.run(60,60,9); long second=c.j.trip.start;
        c.reload(); c.boot++; c.asleep=0; c.gear=10; c.run(1,0,0.4);
        ok(c.j.trip.start==0,"a cold start clears it as well");
        c.gear=12; c.run(60,60,9); ok(c.j.trip.start>second && c.j.trip.km<1.02,"new trip after a cold start");

        // Bins stay bounded and keep every kilometre and kWh.
        c.run(3*3600,100,14);
        Journey.Span trip=c.j.trip;
        ok(trip.bins.size()<=Journey.Span.MAX && trip.width>1,"bounded curve");
        double sum=0, spent=0; for(Journey.Bin b:trip.bins) { sum+=b.km; spent+=b.kwh; }
        near(sum,trip.km,1e-6,"curve distance"); near(spent,trip.kwh,1e-6,"curve energy");
        ByteArrayOutputStream b=new ByteArrayOutputStream(); c.j.write(new DataOutputStream(b));
        ok(b.size()<9000,"small file: "+b.size());
        byte[] file=b.toByteArray();
        c.reload(); same(c.j.trip.km,trip.km); ok(c.j.trip.bins.size()==trip.bins.size(),"curve restored");
        for(byte[] bad:new byte[][]{java.util.Arrays.copyOf(file,file.length-3),new byte[8]}) {
            try { Journey.read(new DataInputStream(new ByteArrayInputStream(bad))); throw new AssertionError("bad file"); }
            catch (IOException expected) { checks++; }
        }

        // Charging: old values stay while plugged in, then a new span and a new trip.
        c.gear=10; c.run(5,0,0.4); double before=c.j.since.km;
        c.charge(50.8); same(c.j.since.km,before);
        c.run(5,0,0.4); same(c.j.since.km,0); ok(c.j.since.kwh==0,"span reset by the charge");
        c.gear=12; c.run(360,50,9);
        near(c.j.since.km,5,0.02,"distance since charge");

        // First start of this version: the last 50 km supply consumption, not the breakdown.
        c.run(3600,60,12);
        Journey seeded=new Journey(); c.push(1,60,12); seeded.record(c.last,c.m);
        near(seeded.since.km,c.m.sinceKm,1e-6,"upgrade keeps the distance");
        near(seeded.since.measuredKm,50,1.01,"known part after upgrade"); near(seeded.since.rate(),20,0.3,"consumption after upgrade");
        ok(seeded.since.detailKm==0,"no invented breakdown");
        Car empty=new Car(); empty.push(1,0,0.4);
        ok(new Reading(empty.m)!=null && Double.isNaN(empty.j.snapshot(empty.m).since.rate),"no data yet");
        System.out.printf("Trip %.2f km, %.1f kWh/100km, drive %.2f aux %.2f regen %.2f kWh%n",p.km,p.rate,p.drive,p.aux,p.regen);
    }

    private static void tripLog() throws Exception {
        File dir=java.nio.file.Files.createTempDirectory("triplog").toFile();
        TripLog log=new TripLog(dir);
        RangeModel m=new RangeModel();
        java.util.List<String> rows=new java.util.ArrayList<>();
        java.util.function.Consumer<Sample> feed=s->{
            if(!m.accept(s)) throw new AssertionError("rejected");
            String row=log.record(s,m); if(row!=null) rows.add(row);
        };
        feed.accept(measured(0,0,80,40));
        for(int i=1;i<=210;i++) { // 3.5 km at 60 km/h and 9 kW: 15 kWh/100km
            Sample s=measured(i,i/60.0,80,40-0.0025*i); s.gear=12; s.kw=9; feed.accept(s);
        }
        Sample p=measured(211,3.5,80,39.47); p.kw=1; feed.accept(p);
        for(int i=0;i<=40;i++) { Sample c=measured(300+60*i,3.5,80+i/2,39.5+0.2*i); c.chargeState=1; feed.accept(c); }
        feed.accept(measured(3000,3.5,100,50.8));
        String events="";
        for(String r:rows) events+=r.split(",")[1]+" ";
        ok(events.trim().equals("start drive km km km park plug charge charge charge charge unplug"),"trip events: "+events);
        String[] km=rows.get(2).split(",");
        ok(Math.abs(Double.parseDouble(km[14])-1)<0.02,"one kilometre per row");
        ok(Math.abs(Double.parseDouble(km[15])-150)<3,"15 kWh/100km is about 150 Wh per km: "+km[15]);
        ok(km.length==TripLog.HEADER.split(",").length,"row matches header");
        java.io.StringWriter text=new java.io.StringWriter();
        log.print(new PrintWriter(text),3);
        String[] printed=text.toString().trim().split("\n");
        ok(printed[0].equals(TripLog.HEADER) && printed.length==5 && printed[2].contains(",charge,")
                && printed[3].contains(",unplug,") && printed[4].startsWith("# rows=3"),"tail of the log");
        // Rotation keeps exactly one older file.
        File current=new File(dir,"trip.csv"), older=new File(dir,"trip.1.csv");
        try(FileOutputStream f=new FileOutputStream(current,true)) { f.write(new byte[(int)TripLog.MAX_BYTES+1]); }
        Sample next=measured(3001,3.51,100,50.8); next.gear=12; next.kw=9; feed.accept(next); // "drive" row
        ok(older.exists() && current.length()<1000,"rotated at 1 MiB");
        ok(new String(java.nio.file.Files.readAllBytes(current.toPath()),"UTF-8").startsWith(TripLog.HEADER),"new file has header");
        for(File f:dir.listFiles()) f.delete(); dir.delete();
    }

    // What a head unit's adbd answers, in the byte order of the wire protocol.
    private static byte[] adbd(int[] commands,String... data) throws Exception {
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        for(int i=0;i<commands.length;i++)AdbShell.send(b,commands[i],7,1,data[i].getBytes("UTF-8"));
        return b.toByteArray();
    }

    private static void adbFails(byte[] answer,String reason) {
        try { AdbShell.run(new ByteArrayInputStream(answer),new ByteArrayOutputStream(),"id"); throw new AssertionError(reason); }
        catch (IOException expected) { checks++; }
    }

    private static void adbShell() throws Exception {
        int[] good={AdbShell.CNXN,AdbShell.OKAY,AdbShell.WRTE,AdbShell.WRTE,AdbShell.CLSE};
        byte[] answer=adbd(good,"device::","","part 一,"," part 二\n","");
        ByteArrayOutputStream sent=new ByteArrayOutputStream();
        ok(AdbShell.run(new ByteArrayInputStream(answer),sent,"appops set x").equals("part 一, part 二"),"output joined");
        DataInputStream out=new DataInputStream(new ByteArrayInputStream(sent.toByteArray()));
        AdbShell.Packet p=AdbShell.read(out); ok(p.command==AdbShell.CNXN,"handshake first");
        p=AdbShell.read(out); ok(p.command==AdbShell.OPEN && new String(p.data,"UTF-8").equals("shell:appops set x\0"),"one shell command");
        for(int i=0;i<2;i++) { p=AdbShell.read(out); ok(p.command==AdbShell.OKAY && p.arg1==7,"acknowledged"); }
        ok(out.read()==-1,"nothing else is sent");
        adbFails(adbd(new int[]{AdbShell.AUTH},"token"),"a unit that wants a key");
        adbFails(adbd(new int[]{AdbShell.CNXN,AdbShell.CLSE},"device::",""),"shell refused");
        adbFails(java.util.Arrays.copyOf(answer,answer.length-10),"connection lost");
        adbFails("HTTP/1.1 400 Bad Request\r\n\r\n".getBytes("UTF-8"),"another service on the port");
        adbFails(new byte[0],"closed at once");
        ok(AdbShell.localNames("").isEmpty(),"no listen setting");
        ok(AdbShell.localNames("tcp:5557,localabstract:").isEmpty(),"no local socket");
        ok(AdbShell.localNames("localabstract:musicdock-adb").toString().equals("[musicdock-adb]"),"another app's socket");
        ok(AdbShell.localNames("tcp:5557, localabstract:a,localabstract:b").toString().equals("[a, b]"),"several sockets");
    }

    public static void main(String[] args) throws Exception {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        gauge(); day(); learning(); parked(); energy(); dynamic(); longTerm(); barVisibility(); monthly();
        regeneration(); upgrade(); energyDomain(); firstLaunch(); coldNight(); journeys(); tripLog(); adbShell();
        if(args.length>0) {
            RangeModel m=restore(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(args[0])));
            RangeModel reloaded=restore(save(m));
            same(m.monthlyKm,reloaded.monthlyKm);same(m.monthlyKwh,reloaded.monthlyKwh);
            same(m.history.distance(),reloaded.history.distance());
            if(m.charging && m.lastSoc==100) highSoc(reloaded);
            System.out.printf("Restored month=%d km=%.3f kWh=%.3f measured=%b history=%.3f today=%.3f since=%.3f%n",
                    m.month,m.monthlyKm,m.monthlyKwh,m.monthMeasured,m.history.distance(),m.dailyKm,m.sinceKm);
        }
        System.out.println("OK  "+checks+" assertions and driving replays");
    }
}
