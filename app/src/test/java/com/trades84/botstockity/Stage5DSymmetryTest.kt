package com.trades84.botstockity

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class Stage5DSymmetryTest {
    private val names = listOf(
        "scan_candles_20261207_125710.json",
        "scan_candles_20261207_141906.json",
        "scan_candles_20261207_195511.json",
        "scan_candles_20261208_080701.json"
    )
    private fun num(src:String,key:String,default:Double=0.0)=Regex("\"" + key + "\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?)").find(src)?.groupValues?.get(1)?.toDouble()?:default
    private fun str(src:String,key:String,default:String="")=Regex("\"" + key + "\"\\s*:\\s*\"([^\" ]*)\"").find(src)?.groupValues?.get(1)?:default
    private fun bool(src:String,key:String)=Regex("\"" + key + "\"\\s*:\\s*(true|false)").find(src)?.groupValues?.get(1)=="true"

    private fun read(name:String):List<DetectedCandle> {
        val json=javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader().use{it.readText()}
        val start=json.indexOf("\"candles\""); val arr=json.indexOf('[',start)
        val end=json.indexOf("],",arr).takeIf{it>arr}?:json.indexOf(']',arr)
        return Regex("\\{[^{}]*\\}").findAll(json.substring(arr+1,end)).map { m ->
            val o=m.value; val top=num(o,"topY").toInt(); val bottom=num(o,"bottomY").toInt()
            val bt=num(o,"bodyTopY").toInt(); val bb=num(o,"bodyBottomY").toInt()
            val open=num(o,"openY").toInt(); val close=num(o,"closeY").toInt(); val x=num(o,"x").toFloat()
            DetectedCandle(x,x.toInt()-2,x.toInt()+2,str(o,"direction","hijau"),top,bottom,bt,bb,open,close,1f,false,bool(o,"temporary"),
                bool(o,"terpotongAtas"),bool(o,"terpotongBawah"),num(o,"topYPrecise",top.toDouble()),num(o,"bottomYPrecise",bottom.toDouble()),
                num(o,"bodyTopYPrecise",bt.toDouble()),num(o,"bodyBottomYPrecise",bb.toDouble()),num(o,"openYPrecise",open.toDouble()),num(o,"closeYPrecise",close.toDouble()))
        }.toList()
    }
    private fun mirror(a:List<DetectedCandle>)=a.map{x->x.copy(direction=if(x.direction=="hijau")"merah" else "hijau",
        topY=-x.bottomY,bottomY=-x.topY,bodyTopY=-x.bodyBottomY,bodyBottomY=-x.bodyTopY,openY=-x.openY,closeY=-x.closeY,
        topYPrecise=-x.bottomYPrecise,bottomYPrecise=-x.topYPrecise,bodyTopYPrecise=-x.bodyBottomYPrecise,
        bodyBottomYPrecise=-x.bodyTopYPrecise,openYPrecise=-x.openYPrecise,closeYPrecise=-x.closeYPrecise)}
    private fun scaled(a:List<DetectedCandle>,k:Double)=a.map{x->x.copy(
        topY=(x.topY*k).toInt(),bottomY=(x.bottomY*k).toInt(),bodyTopY=(x.bodyTopY*k).toInt(),bodyBottomY=(x.bodyBottomY*k).toInt(),
        openY=(x.openY*k).toInt(),closeY=(x.closeY*k).toInt(),topYPrecise=x.topYPrecise*k,bottomYPrecise=x.bottomYPrecise*k,
        bodyTopYPrecise=x.bodyTopYPrecise*k,bodyBottomYPrecise=x.bodyBottomYPrecise*k,openYPrecise=x.openYPrecise*k,closeYPrecise=x.closeYPrecise*k)}
    private fun spaced(a:List<DetectedCandle>,xSpacing:Float)=a.mapIndexed{i,x->x.copy(centerX=i*xSpacing,leftX=(i*xSpacing).toInt()-2,rightX=(i*xSpacing).toInt()+2)}
    private fun values(a:List<DetectedCandle>,timer:String):List<Double> {
        val m=MarketAnalysis.evaluate(a,true,timer)
        val b=Stage5BAnalysis.evaluate(a,m.atr,m.temporaryDecision.contains("ikut"))
        val c=Stage5CAnalysis.candlestick(a,m.candleAgeSeconds)
        val d=Stage5CAnalysis.bollingerEma(a,m.candleAgeSeconds)
        return listOf(m.trend?.strength?:0.0,b.priceAction.strength,b.supportResistance.strength,m.momentum?.strength?:0.0,c.strength,d.strength)
    }
    private fun labels()=listOf("Trend","PriceAction","S/R","Momentum","Candlestick","BollingerEMA")

    @Test fun fourRealScansMirrorAndSixFactorInvariance() {
        println("5D_MIRROR | scan | factor | original | mirrored | error")
        for(name in names) {
            val source=javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader().use{it.readText()}
            val timer=str(source,"scanBuyTime",str(source,"buyTimeAtScan","00:45"))
            val original=read(name); val mirrored=mirror(original)
            val a=values(original,timer); val b=values(mirrored,timer)
            for(i in a.indices) {
                val error=abs(a[i]+b[i])
                println("5D_MIRROR | $name | ${labels()[i]} | ${"%.8f".format(java.util.Locale.US,a[i])} | ${"%.8f".format(java.util.Locale.US,b[i])} | ${"%.8f".format(java.util.Locale.US,error)}")
                assertTrue("mirror ${labels()[i]} $name error=$error",error<0.02)
            }
            val base=a
            for(k in listOf(0.5,2.0)) {
                val result=values(scaled(original,k),timer)
                for(i in base.indices) {
                    val delta=abs(base[i]-result[i])
                    println("5D_SCALE | $name | ${labels()[i]} | factor=$k | base=${base[i]} | changed=${result[i]} | delta=$delta")
                    assertTrue("scale ${labels()[i]} $name x$k delta=$delta",delta<0.02)
                }
            }
            for(x in listOf(7.5f,12.5f,19.0f)) {
                val result=values(spaced(original,x),timer)
                for(i in base.indices) {
                    val delta=abs(base[i]-result[i])
                    println("5D_SPACING | $name | ${labels()[i]} | px=$x | base=${base[i]} | changed=${result[i]} | delta=$delta")
                    assertTrue("spacing ${labels()[i]} $name $x delta=$delta",delta<1e-9)
                }
            }
        }
    }

    @Test fun priceActionAndSupportResistanceRandom100AfterFix() {
        val paBefore=mutableListOf<Double>(); val srBefore=mutableListOf<Double>()
        val paAfter=mutableListOf<Double>(); val srAfter=mutableListOf<Double>()
        repeat(100) { seed ->
            val rnd=Random(5_400+seed); var p=1000.0
            val candles=(0 until 42).map{i->
                val old=p; p+=rnd.nextDouble(-18.0,18.0)
                val high=maxOf(old,p)+rnd.nextDouble(1.0,8.0); val low=minOf(old,p)-rnd.nextDouble(1.0,8.0)
                val x=i*12.5f
                DetectedCandle(x,i*12,i*12+5,if(p>=old)"hijau" else "merah",-high.toInt(),-low.toInt(),
                    -maxOf(old,p).toInt(),-minOf(old,p).toInt(),-old.toInt(),-p.toInt(),1f,false,i==41,
                    topYPrecise=-high,bottomYPrecise=-low,bodyTopYPrecise=-maxOf(old,p),bodyBottomYPrecise=-minOf(old,p),
                    openYPrecise=-old,closeYPrecise=-p)
            }
            val m=MarketAnalysis.evaluate(candles,true,"00:40")
            val temporaryIncluded=m.temporaryDecision.contains("ikut")
            val before=LegacyStage5BAnalysis.evaluate(candles,m.atr,temporaryIncluded)
            val after=Stage5BAnalysis.evaluate(candles,m.atr,temporaryIncluded)
            paBefore+=before.priceAction.strength; srBefore+=before.supportResistance.strength
            paAfter+=after.priceAction.strength; srAfter+=after.supportResistance.strength
        }
        fun stats(phase:String,name:String,v:List<Double>) {
            val neutral=v.count{abs(it)<1e-12}*100.0/v.size
            val strong=v.count{abs(it)>0.5}*100.0/v.size
            println("5D_RANDOM100 | $phase | $name | n=${v.size} | neutral_pct=${"%.1f".format(java.util.Locale.US,neutral)} | abs_gt_0.5_pct=${"%.1f".format(java.util.Locale.US,strong)}")
        }
        stats("BEFORE","PriceAction",paBefore); stats("AFTER","PriceAction",paAfter)
        stats("BEFORE","S/R",srBefore); stats("AFTER","S/R",srAfter)
        assertTrue(paAfter.size==100 && srAfter.size==100)
    }
}
