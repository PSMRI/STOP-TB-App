package org.piramalswasthya.stoptb.model

/** Orders on this tablet still waiting for a device result, per test (TrueNat includes RIF). */
data class PendingDeviceOrderCounts(val xray: Int, val truenat: Int)
