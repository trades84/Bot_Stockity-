package com.trades84.botstockity
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random
class Stage5CAnalysisTest {
 private fun c(o:Double,cl:Double,h:Double,l:Double,i:Int,t:Boolean=false):DetectedCandle {val ot=-o;val ct=-cl;return DetectedCandle(i*12.5f,i*12,i*12+5,if(cl>=o)"hijau" else "merah",-h.toInt(),-l.toInt(),-maxOf(o,cl).toInt(),-minOf(o,cl).toInt(),ot.toInt(),ct.toInt(),1f,false,t,topYPrecise=-h,bottomYPrecise=-l,bodyTopYPrecise=-maxOf(o,cl),bodyBottomYPrecise=-minOf(o,cl),openYPrecise=ot,closeYPrecise=ct)}
 private fun fixture(type:String,temp:Boolean=false):List<DetectedCandle>{val a=mutableListOf<DetectedCandle>();var p=120.0;repeat(8){i->a+=c(p,p-2,p+0.5,p-2.5,i);p-=2};when(type){"hammer"->a+=c(p-0.5,p+0.2,p+0.3,p-4,8,temp);"bull"->{a+=c(p,p-2,p+0.2,p-2.2,8);a+=c(p-2.2,p+2.5,p-2.0,p-2.8,9,temp)};"doji"->a+=c(p,p+0.01,p+1,p-1,8,temp);"none"->a+=c(p,p+0.1,p+0.2,p-0.2,8,temp)};return a}
 @Test fun candlestickDirectionalPatternsAndTemporary(){val h=Stage5CAnalysis.candlestick(fixture("hammer"),null);val b=Stage5CAnalysis.candlestick(fixture("bull"),null);val d=Stage5CAnalysis.candlestick(fixture("doji"),null);val n=Stage5CAnalysis.candlestick(fixture("none"),null);val t=Stage5CAnalysis.candlestick(fixture("bull",true),50);println("C5C_CANDLE | hammer="+h.strength+" "+h.label+" | bullishEngulf="+b.strength+" "+b.label+" | doji="+d.strength+" | none="+n.strength+" | temporary="+t.strength);assertTrue(h.strength>0);assertTrue(b.strength>0);assertTrue(d.strength==0.0);assertTrue(n.strength==0.0);assertTrue(abs(t.strength-b.strength*0.7)<1e-9);assertTrue(t.label.contains("sementara"))}
 @Test fun candlestickUsesConfiguredTemporaryAgeThreshold(){
  val temporary=fixture("hammer",true)
  val excluded=Stage5CAnalysis.candlestick(temporary,100,240)
  val included=Stage5CAnalysis.candlestick(temporary,240,240)
  println("C5C_TEMP_THRESHOLD | age=100 limit=240 included="+excluded.diagnostics["temporaryIncluded"]+" strength="+excluded.strength+" | age=240 limit=240 included="+included.diagnostics["temporaryIncluded"]+" strength="+included.strength)
  assertTrue("temporary candle excluded below configured threshold",excluded.diagnostics["temporaryIncluded"]==false)
  assertTrue("temporary candle excluded from count below threshold",excluded.diagnostics["candleCount"]==temporary.size-1)
  assertTrue("temporary candle included at configured threshold",included.diagnostics["temporaryIncluded"]==true)
  assertTrue("temporary candle included in count at threshold",included.diagnostics["candleCount"]==temporary.size)
  assertTrue("included temporary pattern retains existing 0.7 dampening",abs(included.strength-Stage5CAnalysis.candlestick(fixture("hammer"),null).strength*0.7)<1e-9)
 }

 @Test fun bollingerUpperLowerAndCenter(){var p=100.0;val data=(0 until 60).map{i->val old=p;p=if(i<45)100.0+kotlin.math.sin(i*0.7)*1.0 else p+if(i<53)2.0 else 0.0;c(old,p,maxOf(old,p)+0.2,minOf(old,p)-0.2,i)};val r=Stage5CAnalysis.bollingerEma(data);println("C5C_BOLLINGER | strength="+r.strength+" | "+r.label+" | "+r.detail);assertTrue(abs(r.strength)<=0.85)
  for(scale in listOf(0.5,2.0)){val scaled=data.map{x->x.copy(topYPrecise=x.topYPrecise*scale,bottomYPrecise=x.bottomYPrecise*scale,bodyTopYPrecise=x.bodyTopYPrecise*scale,bodyBottomYPrecise=x.bodyBottomYPrecise*scale,openYPrecise=x.openYPrecise*scale,closeYPrecise=x.closeYPrecise*scale)};assertTrue("Bollinger scale "+scale,abs(r.strength-Stage5CAnalysis.bollingerEma(scaled).strength)<0.05)}
  for(spacing in listOf(7.5f,12.5f,19.0f)){val spaced=data.mapIndexed{i,x->x.copy(centerX=i*spacing,leftX=(i*spacing).toInt()-2,rightX=(i*spacing).toInt()+2)};assertTrue("Bollinger spacing "+spacing,abs(r.strength-Stage5CAnalysis.bollingerEma(spaced).strength)<0.05)}
  val flat=(0 until 42).map{i->c(100.0,100.0,101.0,99.0,i)};val squeeze=Stage5CAnalysis.bollingerEma(flat);assertTrue("squeeze netral",squeeze.strength==0.0)
  val breakout=(0 until 40).map{i->val close=if(i<38)100.0 else if(i==38)110.0 else 130.0;c(100.0,close,maxOf(100.0,close)+0.5,minOf(100.0,close)-0.5,i)};val breakReading=Stage5CAnalysis.bollingerEma(breakout);println("C5C_BREAKOUT | "+breakReading.strength+" | "+breakReading.label);assertTrue("breakout tidak dilawan",breakReading.strength>=0.0)
 }
 @Test fun bollingerUsesConfiguredTemporaryAgeThresholdForM1AndM5(){
  val closed=(0 until 25).map{i->
   val close=100.0+kotlin.math.sin(i*0.7)*2.0+i*0.08
   c(close-0.2,close,close+0.5,close-0.5,i)
  }
  val last=closed.last()
  val temporary=closed+ c(100.0,101.0,102.0,99.5,25,true)
  fun assertBoundary(limit:Int,below:Int,tag:String){
   val excluded=Stage5CAnalysis.bollingerEma(temporary,below,limit)
   val included=Stage5CAnalysis.bollingerEma(temporary,limit,limit)
   val baseline=Stage5CAnalysis.bollingerEma(closed)
   println("C5C_BOLLINGER_TEMP | "+tag+" below="+below+" included="+excluded.diagnostics["temporaryIncluded"]+" count="+excluded.diagnostics["candleCount"]+" | boundary="+limit+" included="+included.diagnostics["temporaryIncluded"]+" count="+included.diagnostics["candleCount"])
   assertTrue(tag+" excludes temporary candle below configured threshold",excluded.diagnostics["temporaryIncluded"]==false)
   assertTrue(tag+" excluded candle count",excluded.diagnostics["candleCount"]==closed.size)
   assertTrue(tag+" excluded result unchanged",abs(excluded.strength-baseline.strength)<1e-12)
   assertTrue(tag+" includes temporary candle at configured threshold",included.diagnostics["temporaryIncluded"]==true)
   assertTrue(tag+" included candle count",included.diagnostics["candleCount"]==temporary.size)
  }
  assertBoundary(50,49,"M1")
  assertBoundary(240,239,"M5")
 }
 @Test fun random1000NeutralStatsAndTrendCorrelation(){val cs=mutableListOf<Double>();val bs=mutableListOf<Double>();val tr=mutableListOf<Double>();repeat(1000){seed->val rnd=Random(53000+seed);var p=200.0;val a=(0 until 42).map{i->val old=p;p+=rnd.nextDouble(-1.5,1.5);c(old,p,maxOf(old,p)+rnd.nextDouble(0.1,1.0),minOf(old,p)-rnd.nextDouble(0.1,1.0),i,i==41)};cs+=Stage5CAnalysis.candlestick(a,50).strength;bs+=Stage5CAnalysis.bollingerEma(a,50).strength;tr+=MarketAnalysis.evaluate(a,true,"00:40").trend?.strength?:0.0};fun stats(n:String,v:List<Double>){val m=v.average();val sd=sqrt(v.sumOf{(it-m)*(it-m)}/999);val med=v.sorted().let{(it[499]+it[500])/2};val medAbs=v.map{abs(it)}.sorted().let{(it[499]+it[500])/2};println("C5C_RANDOM1000 "+n+" | signed_mean="+m+" | SE="+(sd/sqrt(1000.0))+" | abs_gt_0.5="+(v.count{abs(it)>0.5}*0.1)+"% | exact_zero="+(v.count{it==0.0}*0.1)+"% | median_signed="+med+" | median_abs="+medAbs)};stats("Candlestick",cs);stats("BollingerEMA",bs);val mc=cs.average();val mt=tr.average();val cov=cs.indices.sumOf{(cs[it]-mc)*(tr[it]-mt)}/1000;val sc=sqrt(cs.sumOf{(it-mc)*(it-mc)}/1000);val st=sqrt(tr.sumOf{(it-mt)*(it-mt)}/1000);println("C5C_CORRELATION Candlestick_vs_Trend | r="+(cov/(sc*st).coerceAtLeast(1e-12)))
  val mb=bs.average();val covB=bs.indices.sumOf{(bs[it]-mb)*(tr[it]-mt)}/1000;val sb=sqrt(bs.sumOf{(it-mb)*(it-mb)}/1000);println("C5C_CORRELATION BollingerEMA_vs_Trend | r="+(covB/(sb*st).coerceAtLeast(1e-12)));assertTrue(cs.size==1000)}
 @Test fun shootingStarBearishEngulfingAndMirror() {
  fun rising(type:String):List<DetectedCandle> {
   val a=mutableListOf<DetectedCandle>(); var p=100.0
   repeat(8){i->val q=p+2.0;a+=c(p,q,q+0.5,p-0.5,i);p=q}
   if(type=="shooting") a+=c(p+0.1,p-0.1,p+4.5,p-0.2,8)
   else {a+=c(p,p+2.0,p+2.2,p-0.2,8);a+=c(p+2.2,p-3.0,p+2.5,p-3.2,9)}
   return a
  }
  val shooting=Stage5CAnalysis.candlestick(rising("shooting"),null)
  val bearish=Stage5CAnalysis.candlestick(rising("bear"),null)
  println("C5C_REVERSAL | shootingStar="+shooting.strength+" "+shooting.label+" | bearishEngulf="+bearish.strength+" "+bearish.label)
  assertTrue("shooting star SELL",shooting.strength<0.0)
  assertTrue("bearish engulfing SELL",bearish.strength<0.0)
  val base=rising("bear")
  val mirror=base.map{x->x.copy(direction=if(x.direction=="hijau")"merah" else "hijau",
   topY=-x.bottomY,bottomY=-x.topY,bodyTopY=-x.bodyBottomY,bodyBottomY=-x.bodyTopY,
   openY=-x.openY,closeY=-x.closeY,topYPrecise=-x.bottomYPrecise,bottomYPrecise=-x.topYPrecise,
   bodyTopYPrecise=-x.bodyBottomYPrecise,bodyBottomYPrecise=-x.bodyTopYPrecise,
   openYPrecise=-x.openYPrecise,closeYPrecise=-x.closeYPrecise)}
  val forward=Stage5CAnalysis.candlestick(base,null)
  val reverse=Stage5CAnalysis.candlestick(mirror,null)
  println("C5C_MIRROR | original="+forward.strength+" | mirrored="+reverse.strength+" | error="+abs(forward.strength+reverse.strength))
  assertTrue("mirror strength opposite",abs(forward.strength+reverse.strength)<0.05)
  for(scale in listOf(0.5,2.0)){
   val scaled=base.map{x->x.copy(topYPrecise=x.topYPrecise*scale,bottomYPrecise=x.bottomYPrecise*scale,
    bodyTopYPrecise=x.bodyTopYPrecise*scale,bodyBottomYPrecise=x.bodyBottomYPrecise*scale,
    openYPrecise=x.openYPrecise*scale,closeYPrecise=x.closeYPrecise*scale)}
   assertTrue("vertical scale "+scale,abs(forward.strength-Stage5CAnalysis.candlestick(scaled,null).strength)<0.05)
  }
  for(spacing in listOf(7.5f,12.5f,19.0f)){
   val spaced=base.mapIndexed{i,x->x.copy(centerX=i*spacing,leftX=(i*spacing).toInt()-2,rightX=(i*spacing).toInt()+2)}
   assertTrue("x spacing "+spacing,abs(forward.strength-Stage5CAnalysis.candlestick(spaced,null).strength)<0.05)
  }
 }

 @Test fun replayFourRealScansAndTheirVerticalMirrors() {
  val names=listOf("scan_candles_20261207_125710.json","scan_candles_20261207_141906.json","scan_candles_20261207_195511.json","scan_candles_20261208_080701.json")
  fun num(src:String,key:String,default:Double=0.0)=Regex("\"" + key + "\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?)").find(src)?.groupValues?.get(1)?.toDouble()?:default
  fun str(src:String,key:String,default:String="")=Regex("\"" + key + "\"\\s*:\\s*" + "\"" + "([^\"]*)" + "\"").find(src)?.groupValues?.get(1)?:default
  fun bool(src:String,key:String)=Regex("\"" + key + "\"\\s*:\\s*(true|false)").find(src)?.groupValues?.get(1)=="true"
  println("REAL_5C | scan | Trend | PriceAction | S/R | Momentum | Candlestick | BollingerEMA")
  for(name in names){
   val json=javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader().use{it.readText()}
   val start=json.indexOf("\"candles\"");val arr=json.indexOf('[',start)
   val end=json.indexOf("],",arr).takeIf{it>arr}?:json.indexOf(']',arr);val objects=Regex("\\{[^{}]*\\}").findAll(json.substring(arr+1,end)).map{it.value}.toList()
   val candles=objects.map{o->
    val top=num(o,"topY").toInt();val bottom=num(o,"bottomY").toInt();val bt=num(o,"bodyTopY").toInt();val bb=num(o,"bodyBottomY").toInt()
    val open=num(o,"openY").toInt();val close=num(o,"closeY").toInt();val x=num(o,"x").toFloat()
    DetectedCandle(x,x.toInt()-2,x.toInt()+2,str(o,"direction","hijau"),top,bottom,bt,bb,open,close,1f,false,bool(o,"temporary"),
     bool(o,"terpotongAtas"),bool(o,"terpotongBawah"),num(o,"topYPrecise",top.toDouble()),num(o,"bottomYPrecise",bottom.toDouble()),
     num(o,"bodyTopYPrecise",bt.toDouble()),num(o,"bodyBottomYPrecise",bb.toDouble()),num(o,"openYPrecise",open.toDouble()),num(o,"closeYPrecise",close.toDouble()))
   }
   val timer=str(json,"scanBuyTime",str(json,"buyTimeAtScan","00:45"))
   val a5a=MarketAnalysis.evaluate(candles,true,timer)
   val a5b=Stage5BAnalysis.evaluate(candles,num(json,"atr",a5a.atr),a5a.temporaryDecision.contains("ikut"))
   val a5c1=Stage5CAnalysis.candlestick(candles,a5a.candleAgeSeconds)
   val a5c2=Stage5CAnalysis.bollingerEma(candles,a5a.candleAgeSeconds)
   val mirrored=candles.map{x->x.copy(direction=if(x.direction=="hijau")"merah" else "hijau",
    topY=-x.bottomY,bottomY=-x.topY,bodyTopY=-x.bodyBottomY,bodyBottomY=-x.bodyTopY,openY=-x.openY,closeY=-x.closeY,
    topYPrecise=-x.bottomYPrecise,bottomYPrecise=-x.topYPrecise,bodyTopYPrecise=-x.bodyBottomYPrecise,
    bodyBottomYPrecise=-x.bodyTopYPrecise,openYPrecise=-x.openYPrecise,closeYPrecise=-x.closeYPrecise)}
   val m5a=MarketAnalysis.evaluate(mirrored,true,timer)
   val m5b=Stage5BAnalysis.evaluate(mirrored,num(json,"atr",m5a.atr),m5a.temporaryDecision.contains("ikut"))
   val m5c1=Stage5CAnalysis.candlestick(mirrored,m5a.candleAgeSeconds)
   val m5c2=Stage5CAnalysis.bollingerEma(mirrored,m5a.candleAgeSeconds)
   val stored=json.substringAfter("\"factorStrengths\"").substringBefore("}")
   val rows=listOf(
    Triple("Trend",num(stored,"Trend",a5a.trend?.strength?:0.0),m5a.trend?.strength?:0.0),
    Triple("PriceAction",num(stored,"PriceAction",a5b.priceAction.strength),m5b.priceAction.strength),
    Triple("S/R",num(stored,"SupportResistance",a5b.supportResistance.strength),m5b.supportResistance.strength),
    Triple("Momentum",num(stored,"Momentum",a5a.momentum?.strength?:0.0),m5a.momentum?.strength?:0.0),
    Triple("Candlestick",a5c1.strength,m5c1.strength),
    Triple("BollingerEMA",a5c2.strength,m5c2.strength))
   println(name+" | age="+a5a.candleAgeSeconds+" | C2="+a5c2.diagnostics+" | "+rows.joinToString(" | "){it.first+":"+it.second+","+it.third})
   if(name.contains("141906")) assertTrue("upper Bollinger condong SELL",a5c2.strength<0.0)
   else assertTrue("lower Bollinger condong BUY",a5c2.strength>0.0)
   assertTrue("six factors "+name,rows.size==6)
   assertTrue("Candlestick mirror "+name,abs(a5c1.strength+m5c1.strength)<0.05)
   assertTrue("Bollinger mirror "+name,abs(a5c2.strength+m5c2.strength)<0.05)
  }
 }

}
