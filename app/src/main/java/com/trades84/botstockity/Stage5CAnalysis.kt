package com.trades84.botstockity
import kotlin.math.*

data class Stage5CReading(val strength:Double,val label:String,val buy:Int,val sell:Int,val weight:Double,val detail:String,val diagnostics:Map<String,Any> = emptyMap()) {
 val impact:Double get()=strength*weight/2.0
}
object Stage5CAnalysis {
 private data class B(val h:Double,val l:Double,val o:Double,val c:Double,val temp:Boolean)
 private fun bars(input:List<DetectedCandle>)=input.map { c ->
  // Sumbu Y terbalik: harga = -Y; Y lebih kecil berarti harga lebih tinggi.
  B(-(c.topYPrecise.takeIf{it.isFinite()}?:c.topY.toDouble()),-(c.bottomYPrecise.takeIf{it.isFinite()}?:c.bottomY.toDouble()),-(c.openYPrecise.takeIf{it.isFinite()}?:c.openY.toDouble()),-(c.closeYPrecise.takeIf{it.isFinite()}?:c.closeY.toDouble()),c.temporary)
 }
 private fun out(s:Double,l:String,w:Double,d:String,m:Map<String,Any>)=Stage5CReading(s.coerceIn(-1.0,1.0),l,(50+s*50).toInt().coerceIn(0,100),100-(50+s*50).toInt().coerceIn(0,100),w,d,m)
 fun candlestick(input:List<DetectedCandle>,age:Int?,temporaryMinAgeSeconds:Int=45):Stage5CReading {
  val temp=input.lastOrNull()?.temporary==true
  val include=temp && age!=null && age>=temporaryMinAgeSeconds.coerceAtLeast(0)
  val data=bars(input.filterIndexed{i,c->!(c.temporary&&i==input.lastIndex)||include})
  if(data.size<3)return out(0.0,"Belum cukup candle",.15,"Minimal 3 candle",emptyMap())
  val last=data.last();val prev=data[data.lastIndex-1];val p3=data.takeLast(3)
  val ctx=data.dropLast(3).takeLast(5)
  val avg=data.takeLast(10).map{it.h-it.l}.average().coerceAtLeast(1e-9)
  val body=abs(last.c-last.o);val uw=(last.h-max(last.o,last.c)).coerceAtLeast(0.0);val lw=(min(last.o,last.c)-last.l).coerceAtLeast(0.0)
  val down=ctx.size>=4&&ctx.last().c<ctx.first().c;val up=ctx.size>=4&&ctx.last().c>ctx.first().c
  val bull=last.c>last.o;val bear=last.c<last.o;val pb=prev.c>prev.o;val pr=prev.c<prev.o
  val engulf=max(last.o,last.c)>=max(prev.o,prev.c)&&min(last.o,last.c)<=min(prev.o,prev.c)
  var name="Tanpa pola jelas";var dir=0;var mag=0.0;var reversal=false
  val bodyRatio=body/avg
  fun score(bodyPart:Double,wickPart:Double)=((.25+.55*(bodyPart/1.5).coerceIn(0.0,1.0)+.20*(wickPart/2.0).coerceIn(0.0,1.0))).coerceIn(0.0,1.0)
  when {
   p3.all{it.c>it.o}&&p3[1].c>p3[0].c&&p3[2].c>p3[1].c->{name="Three white soldiers";dir=1;mag=score(p3.map{abs(it.c-it.o)/avg}.average(),p3.map{((it.h-max(it.o,it.c))+(min(it.o,it.c)-it.l))/avg}.average())}
   p3.all{it.c<it.o}&&p3[1].c<p3[0].c&&p3[2].c<p3[1].c->{name="Three black crows";dir=-1;mag=score(p3.map{abs(it.c-it.o)/avg}.average(),p3.map{((it.h-max(it.o,it.c))+(min(it.o,it.c)-it.l))/avg}.average())}
   bull&&pr&&engulf->{name="Bullish engulfing";dir=1;reversal=true;mag=score(bodyRatio,(uw+lw)/avg)}
   bear&&pb&&engulf->{name="Bearish engulfing";dir=-1;reversal=true;mag=score(bodyRatio,(uw+lw)/avg)}
   body<=avg*.10&&uw+lw>=avg*.35&&min(uw,lw)>=max(uw,lw)*.40->{name="Doji"}
   body>0&&lw>=body*2&&uw<=body*.60&&body<=avg*.45->{name="Hammer";dir=1;reversal=true;mag=score(bodyRatio,lw/avg)}
   body>0&&uw>=body*2&&lw<=body*.60&&body<=avg*.45->{name="Shooting star";dir=-1;reversal=true;mag=score(bodyRatio,uw/avg)}
  }
  if(reversal&&((dir>0&&!down)||(dir<0&&!up)))mag*=.65
  if(reversal&&((dir>0&&down)||(dir<0&&up)))mag=(mag*1.15).coerceAtMost(1.0)
  if(temp&&include&&dir!=0)mag*=.7
  val s=if(dir==0)0.0 else dir*mag
  val context=if(down)"setelah turun" else if(up)"setelah naik" else "tanpa tren kuat"
  val label=if(dir==0)name else name+" "+context+" • "+(abs(s)*100).toInt()+"%"+if(temp&&include)" • sementara" else ""
  val detail="Pola: "+name+"\nKonteks 5 candle: "+context+"\nBody/rata-rata: "+fmt(bodyRatio)+"\nWick atas/rata-rata: "+fmt(uw/avg)+"\nWick bawah/rata-rata: "+fmt(lw/avg)+"\nStrength: "+fmt(s)+"\nDampak: "+fmt(s*.15/2)+"\nBobot: 15%"+if(temp)"\nCandle sementara: "+if(include)"ikut, dikali 0.7" else "dibuang" else ""
  return out(s,label,.15,detail,mapOf("pattern" to name,"context" to context,"bodyToAverage" to bodyRatio,"upperWickToAverage" to uw/avg,"lowerWickToAverage" to lw/avg,"temporaryIncluded" to include,"candleCount" to data.size,"strength" to s,"label" to label,"buy" to (50+s*50).toInt().coerceIn(0,100),"sell" to (100-(50+s*50).toInt().coerceIn(0,100)),"weight" to 0.15,"impact" to (s*0.15/2)))
 }
 fun bollingerEma(input:List<DetectedCandle>,age:Int?=null,temporaryMinAgeSeconds:Int=45):Stage5CReading {
  val hasTemporary=input.lastOrNull()?.temporary==true;val includeTemporary=hasTemporary&&age!=null&&age>=temporaryMinAgeSeconds.coerceAtLeast(0)
  val data=bars(input.filterIndexed{i,c->!(c.temporary&&i==input.lastIndex)||includeTemporary});val c=data.map{it.c}
  if(c.size<20)return out(0.0,"Belum cukup data",.10,"Bollinger 20 memerlukan 20 close",mapOf("candleCount" to data.size,"temporaryIncluded" to includeTemporary))
  fun band(i:Int):Triple<Double,Double,Double>{val w=c.subList(i-19,i+1);val m=w.average();val sd=sqrt(w.sumOf{(it-m)*(it-m)}/20.0);return Triple(m,m+2*sd,m-2*sd)}
  val (mid,upper,lower)=band(c.lastIndex);val width=(upper-lower)/abs(mid).coerceAtLeast(1e-9);val pb=if(upper==lower).5 else (c.last()-lower)/(upper-lower)
  var ema=c.first();val alpha=2.0/22.0;c.drop(1).forEach{ema=alpha*it+(1-alpha)*ema}
  val trueRanges=(data.size-14 until data.size).map{i->val prev=if(i==0)data[i].c else data[i-1].c;max(data[i].h-data[i].l,max(abs(data[i].h-prev),abs(data[i].l-prev)))};val atr=trueRanges.average().coerceAtLeast(1e-9);val dist=(c.last()-ema)/atr
  val widths=(19..c.lastIndex).map{val b=band(it);(b.second-b.third)/abs(b.first).coerceAtLeast(1e-9)};val q=widths.sorted()[((widths.size-1)*.25).toInt()]
  val squeeze=width<=q&&widths.size>=4
  val prevBand=band(c.lastIndex-1);val prevWidth=(prevBand.second-prevBand.third)/abs(prevBand.first).coerceAtLeast(1e-9)
  val breakout=if(c.last()>upper&&c[c.lastIndex-1]>prevBand.second)1 else if(c.last()<lower&&c[c.lastIndex-1]<prevBand.third)-1 else 0
  val widening=width>prevWidth
  val pbSignal=when{pb in .4.. .6->0.0;pb>=.6->-((pb-.6)/.4).coerceIn(0.0,1.0);else->((.4-pb)/.4).coerceIn(0.0,1.0)}
  val emaSignal=if(abs(dist)<.25)0.0 else -dist/2.0
  var s=if(pb in .4.. .6)0.0 else tanh(pbSignal*.7+emaSignal.coerceIn(-1.0,1.0)*.3)*.85
  var label=when{pb in .4.. .6->"Netral";pb>=.9||dist>=2.0->"%B "+fmt(pb)+" • dekat pita atas • condong SELL";pb<=.1||dist<=-2.0->"%B "+fmt(pb)+" • dekat pita bawah • condong BUY";s<0->"%B "+fmt(pb)+" • condong SELL";else->"%B "+fmt(pb)+" • condong BUY"}
  if(squeeze){s=0.0;label="Squeeze • netral"}
  if(breakout!=0&&widening){val breakoutBaseStrength=tanh(pbSignal*.7+emaSignal.coerceIn(-1.0,1.0)*.3)*.85;val breakoutMagnitude=if(squeeze)abs(s) else max(abs(s),abs(breakoutBaseStrength)).coerceIn(0.0,.85);s=if(breakout>0)breakoutMagnitude else -breakoutMagnitude;label=if(s==0.0)"Breakout pita • netral" else "Breakout pita • searah"}
  s=s.coerceIn(-.85,.85)
  val detail="%B: "+fmt(pb)+"\nBandwidth: "+fmt(width)+"\nJarak EMA21: "+fmt(dist)+" ATR\nEMA21: "+fmt(ema)+"\nSqueeze kuartil bawah: "+squeeze+"\nBreakout dua close melebar: "+(breakout!=0&&widening)+"\nStrength: "+fmt(s)+"\nDampak: "+fmt(s*.10/2)+"\nBobot: 10%"
  return out(s,label,.10,detail,mapOf("percentB" to pb,"bandwidth" to width,"distanceEma21Atr" to dist,"ema21" to ema,"squeeze" to squeeze,"breakoutDirection" to breakout,"temporaryIncluded" to includeTemporary,"candleCount" to data.size,"strength" to s,"label" to label,"buy" to (50+s*50).toInt().coerceIn(0,100),"sell" to (100-(50+s*50).toInt().coerceIn(0,100)),"weight" to 0.10,"impact" to (s*0.10/2)))
 }
 private fun fmt(x:Double)="%.4f".format(java.util.Locale.US,x)
}
