package com.aitech.weartak_civ.service

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CompanionSelfPliTest {
    @Test fun distinguishesSelfPositionFromOtherGatewayTraffic() {
        fun gateway(uid: String, type: String) = JSONObject()
            .put("msgType", "gateway_cot")
            .put("cot", """<event uid="$uid" type="$type"/>""")

        assertTrue(isCompanionSelfPli(JSONObject().put("msgType", "pli"), "watch"))
        assertTrue(isCompanionSelfPli(gateway("watch", "a-f-G-U-C"), "watch"))
        assertFalse(isCompanionSelfPli(gateway("other", "a-f-G-U-C"), "watch"))
        assertFalse(isCompanionSelfPli(gateway("watch", "b-a-o"), "watch"))
        assertFalse(isCompanionSelfPli(gateway("watch", "b-m-p-s-p-i"), "watch"))
        assertFalse(isCompanionSelfPli(JSONObject().put("msgType", "chat"), "watch"))
    }
}
