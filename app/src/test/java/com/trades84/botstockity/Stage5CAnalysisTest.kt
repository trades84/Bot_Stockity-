package com.trades84.botstockity
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random
class Stage5CAnalysisTest {
 private fun c(o:Double,cl:Double,h:Double,l:Double,i:Int,t:Boolean=false):DetectedCandle {val ot=-o;val ct=-cl;return DetectedCandle(i*12.5f,i*12,i*12+5,if(cl>=o)"hijau" else "merah",-h.toInt(),-l.toInt(),-maxOf(o,cl).toInt(),-minOf(o,cl).toInt(),ot.toInt(),ct.toInt(),1f,false,t,topYPrecise=-h,bottomYPrecise=-l,bodyTopYPrecise=-maxOf(o,cl),bodyBottomYPrecise=-minOf(o,cl),openYPrecise=ot,closeYPrecise=ct)}
 private fun fixture(type:String,temp:Boolean=false):List<DetectedCandle>{val a=mutableListOf<DetectedCandle>();var p=120.0;repeat(8){i->a+=c(p,p-2,p+.5,p-2.5,i);p-=2};when(type){"hammer"->a+=c(p-.5,p+.2,p+.3,p-4,8,temp);"bull"->{a+=c(p,p-2,p+.2,p-2.2,8);a+=c(p-2.2,p+2.5,p-2.0,p-2.8,9,temp)};"doji"->a+=c(p,p+.01,p+1,p-1,8,temp);"none"->a+=c(p,p+.1,p+.2,p-.2,8,temp)};return a}
 @Test fun candlestickDirectionalPatternsAndTemporary(){val h=Stage5CAnalysis.candlestick(fixture("hammer"),null);val b=Stage5CAnalysis.candlestick(fixture("bull"),null);val d=Stage5CAnalysis.candlestick(fixture("doji"),null);val n=Stage5CAnalysis.candlestick(fixture("none"),null);val t=Stage5CAnalysis.candlestick(fixture("bull",true),50);println("C5C_CANDLE | hammer="+h.strength+" "+h.label+" | bullishEngulf="+b.strength+" "+b.label+" | doji="+d.strength+" | none="+n.strength+" | temporary="+t.strength);assertTrue(h.strength>0);assertTrue(b.strength>0);assertTrue(d.strength==0.0);assertTrue(n.strength==0.0);assertTrue(abs(t.strength)<abs(b.strength))}
 @Test fun shootingStarBearishEngulfingAndMirror() {
  fun rising(type:String):List<DetectedCandle> {
   val a=mutableListOf<DetectedCandle>();var p=100.0
   repeat(8){i->val q=p+2.0;a+=c(p,q,q+0.5,p-0.5,i);p=q}
   if(type=="shooting") a+=c(p,p+0.1,p+4.5,p-0.1,8)
   else {a+=c(p,p+2.0,p+2.2,p-0.2,8);a+=c(p+2.2,p-3.0,p+2.5,p-3.2,9)}
   return a
  }
  val shooting=Stage5CAnalysis.candlestick(rising("shooting"),null)
  val bearish=Stage5CAnalysis.candlestick(rising("bear"),null)
  println("C5C_REVERSAL | shootingStar="+shooting.strength+" "+shooting.label+" | bearishEngulf="+bearish.strength+" "+bearish.label)
  assertTrue("shooting star SELL",shooting.strength<0.0)
  assertTrue("bearish engulfing SELL",bearish.strength<0.0)
  val base=rising("bear")
  val mirror=base.map { x -> x.copy(direction=if(x.direction=="hijau")"merah" else "hijau",
   topY=-x.bottomY,bottomY=-x.topY,bodyTopY=-x.bodyBottomY,bodyBottomY=-x.bodyTopY,
   openY=-x.closeY,closeY=-x.openY,topYPrecise=-x.bottomYPrecise,bottomYPrecise=-x.topYPrecise,
   bodyTopYPrecise=-x.bodyBottomYPrecise,bodyBottomYPrecise=-x.bodyTopYPrecise,
   openYPrecise=-x.closeYPrecise,closeYPrecise=-x.openYPrecise) }
  val forward=Stage5CAnalysis.candlestick(base,null)
  val reverse=Stage5CAnalysis.candlestick(mirror,null)
  println("C5C_MIRROR | original="+forward.strength+" | mirrored="+reverse.strength+" | error="+abs(forward.strength+reverse.strength))
  assertTrue("mirror strength opposite",abs(forward.strength+reverse.strength)<0.05)
  for(scale in listOf(0.5,2.0)) {
   val scaled=base.map{x->x.copy(topYPrecise=x.topYPrecise*scale,bottomYPrecise=x.bottomYPrecise*scale,
    bodyTopYPrecise=x.bodyTopYPrecise*scale,bodyBottomYPrecise=x.bodyBottomYPrecise*scale,
    openYPrecise=x.openYPrecise*scale,closeYPrecise=x.closeYPrecise*scale)}
   assertTrue("vertical scale "+scale,abs(forward.strength-Stage5CAnalysis.candlestick(scaled,null).strength)<0.05)
  }
  for(spacing in listOf(7.5f,12.5f,19f)) {
   val spaced=base.mapIndexed{i,x->x.copy(centerX=i*spacing,leftX=(i*spacing).toInt()-2,rightX=(i*spacing).toInt()+2)}
   assertTrue("x spacing "+spacing,abs(forward.strength-Stage5CAnalysis.candlestick(spaced,null).strength)<0.05)
  }
 }
 @Test fun bollingerUpperLowerAndCenter(){var p=100.0;val data=(0 until 60).map{i->val old=p;p=if(i<45)100.0+kotlin.math.sin(i*.7)*1.0 else p+if(i<53)2.0 else 0.0;c(old,p,maxOf(old,p)+.2,minOf(old,p)-.2,i)};val r=Stage5CAnalysis.bollingerEma(data);println("C5C_BOLLINGER | strength="+r.strength+" | "+r.label+" | "+r.detail);assertTrue(abs(r.strength)<=.85)}
 @Test fun random1000NeutralStatsAndTrendCorrelation(){val cs=mutableListOf<Double>();val bs=mutableListOf<Double>();val tr=mutableListOf<Double>();repeat(1000){seed->val rnd=Random(53000+seed);var p=200.0;val a=(0 until 42).map{i->val old=p;p+=rnd.nextDouble(-1.5,1.5);c(old,p,maxOf(old,p)+rnd.nextDouble(.1,1.0),minOf(old,p)-rnd.nextDouble(.1,1.0),i,i==41)};cs+=Stage5CAnalysis.candlestick(a,50).strength;bs+=Stage5CAnalysis.bollingerEma(a).strength;tr+=MarketAnalysis.evaluate(a,true,"00:40").trend?.strength?:0.0};fun stats(n:String,v:List<Double>){val m=v.average();val sd=sqrt(v.sumOf{(it-m)*(it-m)}/999);val med=v.map{abs(it)}.sorted().let{(it[499]+it[500])/2};println("C5C_RANDOM1000 "+n+" | signed_mean="+m+" | SE="+(sd/sqrt(1000.0))+" | abs_gt_0.5="+(v.count{abs(it)>.5}*.1)+"% | exact_zero="+(v.count{it==0.0}*.1)+"% | median_abs="+med)};stats("Candlestick",cs);stats("BollingerEMA",bs);val mc=cs.average();val mt=tr.average();val cov=cs.indices.sumOf{(cs[it]-mc)*(tr[it]-mt)}/1000;val sc=sqrt(cs.sumOf{(it-mc)*(it-mc)}/1000);val st=sqrt(tr.sumOf{(it-mt)*(it-mt)}/1000);println("C5C_CORRELATION Candlestick_vs_Trend | r="+(cov/(sc*st).coerceAtLeast(1e-12)));assertTrue(cs.size==1000)}
}
