package com.adrianrb.webgptcustom

/** Two independent, agreeing observations of the same project, route and document before reveal. */
class ProjectEvidenceGate {
    private data class Evidence(
        val route:String,
        val projectId:String,
        val projectName:String,
        val epoch:Long,
        val since:Long
    )
    private var evidence:Evidence?=null
    fun reset(){ evidence=null }
    fun observe(route:String,projectId:String,projectName:String,epoch:Long,now:Long):Boolean {
        val old=evidence
        if(old==null || old.route!=route || old.projectId!=projectId ||
            old.projectName!=projectName || old.epoch!=epoch || now<old.since) {
            evidence=Evidence(route,projectId,projectName,epoch,now)
            return false
        }
        return now-old.since>=200L
    }
}
