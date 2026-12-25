package music.phase

// Store the last input synchronously: a tap can deliver both callbacks in one frame.
internal class SeekGate {
    var dragging=false
        private set
    private var target=0L
    private var pendingUntil=0L

    fun preview(value:Float){
        dragging=true
        target=value.toLong()
    }
    fun finish(duration:Long,now:Long,seek:(Long)->Unit):Long?{
        if(!dragging)return null
        target=target.coerceIn(0,duration)
        pendingUntil=now+1500
        dragging=false
        seek(target)
        return target
    }
    fun accept(position:Long,now:Long):Boolean{
        if(dragging)return false
        if(now<pendingUntil && kotlin.math.abs(position-target)>250)return false
        pendingUntil=0
        return true
    }
}
