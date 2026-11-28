package com.adrianrb.webgptcustom

/** Two independently timed checks of the same route/title/document before reveal. */
class FilterEvidenceGate {
    private data class Evidence(val route:String,val title:String,val epoch:Long,val since:Long)
    private var evidence:Evidence?=null
    fun reset(){evidence=null}
    fun observe(route:String,title:String,epoch:Long,now:Long):Boolean {
        val old=evidence
        if(old==null || old.route!=route || old.title!=title || old.epoch!=epoch || now<old.since) {
            evidence=Evidence(route,title,epoch,now)
            return false
        }
        return now-old.since>=200L
    }
}
