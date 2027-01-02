package io.github.longhangoc.nextpult

import org.json.JSONArray
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ProtocolTest {
    private val key = ByteArray(32) { it.toByte() }
    private val note = Msg.Note("0|pkg|1", "com.zing.zalo", "Zalo", "Mẹ", "Ăn cơm chưa 🍚", true)

    @Test fun everyMessageRoundTrips() {
        val all = listOf(note, Msg.Icon("a.b", "AAAA"), Msg.Hello("tok:en", "Pixel 7a"), Msg.Welcome("Xiaomi 17 Pro"), Msg.Reply("id", "Mẹ", "r1", "dạ rồi", 5L), Msg.Result("r1", false, "thông báo gốc không còn"))
        for (m in all) assertEquals(m, open(seal(m, key), key))
        assertNotEquals(seal(note, key), seal(note, key))
    }

    @Test fun everyMessageCanCarryTheBattery() {
        val battery = Msg.Ping(62, true)
        assertEquals(battery, batteryOf(seal(note, key, battery), key))
        assertEquals(note, open(seal(note, key, battery), key))
        assertEquals(battery, batteryOf(seal(battery, key), key))
        assertNull(batteryOf(seal(note, key), key)) // from an older version
        assertEquals(Msg.Ping(9, false), batteryOf(seal(Msg.Ping(9, false), key, battery), key)) // its own level wins
        assertNull(batteryOf(seal(Msg.Ping(-1, false), key), key)) // the phone does not know
        assertEquals("none", priority(Msg.Ping(-1, false)))
        val long = note.copy(text = "ơ".repeat(5000))
        assertEquals(battery, batteryOf(seal(long, key, battery), key)) // the text is cut, not the battery
        val icon = Msg.Icon("a.b", "A".repeat(2400))
        assertEquals(icon, open(seal(icon, key, battery), key)) // an icon has no room to spare
    }

    @Test fun theLastContactIsNeverInTheFuture() {
        assertEquals(900L, lastContact(seen = 500, sent = 900, now = 1000))
        assertEquals(900L, lastContact(seen = 900, sent = 500, now = 1000))
        assertEquals(1000L, lastContact(seen = 500, sent = 5000, now = 1000))
        assertEquals(1000L, lastContact(seen = 9000, sent = 500, now = 1000)) // this phone's clock was set back
    }

    @Test fun wrongKeyOrGarbage() {
        assertNull(open(seal(note, key), ByteArray(32)))
        for (bad in listOf("", "abc", "!!!", Base64.getEncoder().encodeToString(ByteArray(64)))) assertNull(open(bad, key))
    }

    @Test fun longVietnameseAndEmoji() {
        val long = "ế😀\"\n".repeat(2000)
        val big = listOf(
            note.copy(text = long), Msg.Note(long, long, long, long, long, true), Msg.Reply("id", "Mẹ", "r", long, 1L),
        )
        for (m in big) {
            val payload = seal(m, key)
            assertTrue(Base64.getDecoder().decode(payload).size <= 2500)
            val out = open(payload, key)!!
            assertFalse(out.toString().contains('?'))
            assertEquals(out.toString(), String(out.toString().toByteArray(), Charsets.UTF_8))
        }
        val cut = open(seal(note.copy(text = long), key), key) as Msg.Note
        assertEquals("Mẹ", cut.title)
        assertTrue(cut.text.isNotEmpty() && long.startsWith(cut.text))
    }

    @Test fun pairingQr() {
        val p = Pairing("https://w.example", "tok:en", key)
        val back = parsePairing(p.toQr())!!
        assertEquals(p.url, back.url)
        assertEquals(p.token, back.token)
        assertArrayEquals(key, back.key)
    }

    @Test fun badQr() {
        val good = Pairing("https://w.example", "t", key).toQr()
        val bad = listOf(
            "rác", "{}", "https://w.example",
            good.replace("https", "http"),
            good.replace("\"v\":1", "\"v\":2"),
            good.replace("\"token\":\"t\"", "\"token\":\"\""),
            Pairing("https://w.example", "t", ByteArray(16)).toQr(),
        )
        for (qr in bad) assertNull(qr, parsePairing(qr))
    }

    @Test fun workerUrl() {
        assertEquals("https://w.example", parseWorkerUrl(" https://w.example/ "))
        assertEquals("https://w.example:8443", parseWorkerUrl("https://w.example:8443"))
        for (bad in listOf("http://w.example", "w.example", "https://", "https://a b", "https://u@w.example", "https://w.example/x", "https://w.example?x=1")) {
            assertNull(bad, parseWorkerUrl(bad))
        }
    }

    @Test fun filter() {
        fun f(pkg: String = "com.zalo", ongoing: Boolean = false, summary: Boolean = false, fp: String = "a", last: String? = null) =
            shouldForward(pkg, setOf("com.zalo", "io.github.longhangoc.nextpult"), ongoing, summary, fp, last)
        assertTrue(f())
        assertTrue(f(fp = "b", last = "a"))
        assertFalse(f(pkg = "io.github.longhangoc.nextpult"))
        assertFalse(f(pkg = "com.other"))
        assertFalse(f(ongoing = true))
        assertFalse(f(summary = true))
        assertFalse(f(last = "a"))
    }

    @Test fun httpOutcome() {
        assertEquals(Outcome.DONE, outcome(200))
        for (code in listOf(429, 500, 502, 503)) assertEquals(Outcome.RETRY, outcome(code))
        assertEquals(Outcome.UNPAIR, outcome(410))
        for (code in listOf(400, 404)) assertEquals(Outcome.DROP, outcome(code))
    }

    @Test fun queuedMessageBelongsToOnePairing() {
        val p = Pairing("https://w.example", "t", key)
        assertEquals(pairId(p), pairId(parsePairing(p.toQr())!!))
        assertNotEquals(pairId(p), pairId(Pairing(p.url, "t2", key)))
        assertNotEquals(pairId(p), pairId(Pairing(p.url, "t", ByteArray(32))))
    }

    @Test fun serverConfig() {
        val good = """{"senderId":"4","apiKey":"3","appId":"2","projectId":"1","extra":"x"}"""
        assertEquals("""{"projectId":"1","appId":"2","apiKey":"3","senderId":"4"}""".length, parseConfig(good)!!.length)
        for (bad in listOf("", "{}", good.replace("\"appId\":\"2\"", "\"appId\":\"\""), good.replace("\"apiKey\":\"3\",", ""))) {
            assertNull(bad, parseConfig(bad))
        }
    }

    @Test fun oldestMirroredNotificationsMakeRoom() {
        val active = (1..41).map { "n$it" to it.toLong() }.shuffled()
        assertEquals(listOf("n1", "n2"), toCancel(active, "new", 40))
        assertEquals(emptyList<String>(), toCancel(active.take(39), "new", 40))
        assertEquals(listOf("n1"), toCancel(active, "n5", 40))
    }

    @Test fun staleOrRepeatedReplyIsIgnored() {
        val now = 1_000_000_000L
        val reply = Msg.Reply("id", "An", "r1", "ok", now - 1000)
        assertTrue(acceptReply(reply, now, emptySet()))
        assertFalse(acceptReply(reply, now, setOf("r1")))
        assertFalse(acceptReply(reply.copy(at = now - 11 * 60_000), now, emptySet()))
    }

    @Test fun iconNameCannotLeaveItsFolder() {
        assertTrue(isPackageName("com.zing.zalo"))
        for (bad in listOf("", "..", "../x", "a/b", "a..b", ".a")) assertFalse(bad, isPackageName(bad))
    }

    @Test fun history() {
        var list = JSONArray()
        list = addEntry(list, entry(note, 1), 3)
        list = addEntry(list, entry(note, 2), 3) // same notification, same text
        assertEquals(1, list.length())
        list = addEntry(list, entry(note.copy(text = "2"), 3), 3)
        list = addEntry(list, entry(note.copy(text = "3"), 4), 3)
        list = addEntry(list, entry(note.copy(text = "4"), 5), 3)
        assertEquals(listOf("2", "3", "4"), (0 until list.length()).map { list.getJSONObject(it).getString("text") })
        list = addEntry(list, replyEntry(note.id, "r1", "dạ", 6), 3)
        list = setStatus(list, "r1", "failed", "hết hạn")
        assertEquals("hết hạn", list.getJSONObject(2).getString("reason"))
        list = setStatus(list, "r1", "sent")
        // The result can overtake the server's answer: a final state is never downgraded.
        list = setStatus(list, "r1", "server")
        assertEquals("sent", list.getJSONObject(2).getString("status"))
    }

    @Test fun replyWithoutAnswerStopsSayingSending() {
        val now = 100_000_000L
        assertEquals(ReplyState.SENDING, replyState("sending", now - 60_000, now))
        assertEquals(ReplyState.NOT_LEFT, replyState("sending", now - 12 * 60_000, now))
        assertEquals(ReplyState.WAITING, replyState("server", now - 60_000, now))
        assertEquals(ReplyState.NO_ANSWER, replyState("server", now - 12 * 60_000, now))
        assertEquals(ReplyState.SENT, replyState("sent", 0, now))
        assertEquals(ReplyState.FAILED, replyState("failed", 0, now))
    }

    @Test fun historyRowKeysAreUniqueAndKeptWhenNewRowsArrive() {
        val old = listOf(entry(note, 5), entry(note.copy(text = "b"), 5), replyEntry(note.id, "r1", "dạ", 5))
        val keys = rowKeys(old)
        assertEquals(3, keys.toSet().size)
        // Newest first: a new row goes in front and must not rename the ones already shown.
        assertEquals(keys, rowKeys(listOf(entry(note.copy(text = "c"), 9)) + old).drop(1))
    }

    @Test fun versionsCompareByNumberNotText() {
        assertTrue(isNewer("v0.15", "0.14"))
        assertTrue(isNewer("v0.100", "0.99"))
        assertTrue(isNewer("1.0", "0.15"))
        for (tag in listOf("v0.14", "v0.9", "v0.14.0", "", "vX", "nightly")) assertFalse(tag, isNewer(tag, "0.14"))
    }

    @Test fun releaseNeedsAnApkFromGitHub() {
        fun json(url: String, name: String = "nextpult.apk") =
            """{"tag_name":"v0.15","assets":[{"name":"notes.txt","browser_download_url":"https://github.com/x"},{"name":"$name","browser_download_url":"$url"}]}"""
        val good = "https://github.com/longhangoc/NextPult/releases/download/v0.15/nextpult.apk"
        assertEquals(Release("v0.15", good), parseRelease(json(good)))
        for (bad in listOf(json(good.replace("https", "http")), json("https://evil.example/a.apk"), json(good, "a.zip"), "{}", "")) {
            assertNull(bad, parseRelease(bad))
        }
    }

    @Test fun downloadPercentNeedsAKnownSize() {
        assertEquals(0, percent(0, 200))
        assertEquals(50, percent(100, 200))
        assertEquals(100, percent(300, 200))
        assertEquals(99, percent(2_999_999_999, 3_000_000_000))
        assertNull(percent(100, -1)) // the server did not say how big the file is
        assertNull(percent(100, 0))
    }

    @Test fun newMessagesSurviveTheRoundTrip() {
        val key = ByteArray(32) { 1 }
        for (msg in listOf(Msg.Gone("0|a|1"), Msg.Check("c1"), Msg.Ping(62, true), note.copy(call = true))) {
            assertEquals(msg, open(seal(msg, key), key))
        }
    }

    @Test fun onlyAnIncomingCallRings() {
        assertTrue(isRinging("call", false, 1))
        assertFalse(isRinging("call", true, 2)) // answered call that still has a full screen intent
        assertTrue(isRinging("call", true, 0)) // apps without CallStyle
        assertFalse(isRinging("call", false, 0))
        assertFalse(isRinging("msg", true, 1))
        assertFalse(isRinging(null, true, 0))
    }

    @Test fun goneRemovesOnlyThatNotification() {
        val tags = listOf("0|a|1#5", "0|a|1#9", "0|a|10#5", "0|a|1", "status")
        assertEquals(listOf("0|a|1#5", "0|a|1#9"), goneTags(tags, "0|a|1"))
    }

    @Test fun twoCallsFromOnePersonAreBothKept() {
        val call = note.copy(call = true)
        val list = addEntry(addEntry(JSONArray(), entry(call, 1), 10), entry(call, 2), 10)
        assertEquals(2, list.length())
    }

    @Test fun replyKeepsTheTitleSoItCanBeSentAgain() {
        assertEquals("Lan", replyEntry("i", "r", "ok", 1, "Lan").getString("title"))
    }

    @Test fun searchIgnoresCaseAndVietnameseAccents() {
        val a = entry(note.copy(app = "Messenger", title = "Đỗ Hà", text = "Ăn cơm chưa"), 1)
        val b = entry(note.copy(app = "Gmail", title = "Bank", text = "OTP 1234"), 2)
        val rows = listOf(a, b)
        assertEquals(listOf(a), searchHistory(rows, "do ha", null))
        assertEquals(listOf(a), searchHistory(rows, "COM", null))
        assertEquals(listOf(b), searchHistory(rows, "gmail", null))
        assertEquals(rows, searchHistory(rows, "  ", null))
        assertEquals(listOf(b), searchHistory(rows, "", "Gmail"))
        assertEquals(emptyList<Any>(), searchHistory(rows, "otp", "Messenger"))
    }

    @Test fun findsOneTimeCodes() {
        for ((title, text, code) in listOf(
            Triple("Google", "G-483920 is your Google verification code.", "483920"),
            Triple("Facebook", "123 456 là mã xác nhận của bạn", "123456"),
            Triple("VCB", "Ma OTP la 482913, het han sau 2 phut", "482913"),
            Triple("Bank", "So tien 500000 VND toi TK 0123456789. Ma OTP: 7741", "7741"),
            Triple("Shop", "Your code: 902-114.", "902114"),
            Triple("Mã xác thực", "Nhập 55012 để tiếp tục", "55012"),
        )) {
            assertEquals(text, code, otpCode(title, text))
        }
    }

    @Test fun ignoresNumbersThatAreNotCodes() {
        for (text in listOf(
            "Khuyến mãi 5000 suất", // "mãi" is not "mã"
            "Hẹn 2030 nhé", // no keyword
            "Mã giảm giá cho đơn 200000đ", // an amount
            "Gọi 0912345678 để nhận mã", // a phone number
            "Your code review has 12 comments",
            "Ma OTP khong duoc chia se. So du 1,250,000 VND",
        )) {
            assertNull(text, otpCode("Tin", text))
        }
    }

    @Test fun onlyWhatCannotWaitWakesTheOtherPhone() {
        assertEquals("none", priority(Msg.Ping(62, false)))
        assertEquals("none", priority(Msg.Ping(10, true)))
        assertNull(priority(Msg.Ping(10, false))) // shows a warning
        assertEquals("normal", priority(Msg.Gone("k")))
        assertNull(priority(Msg.Gone("k", call = true))) // must stop ringing
        assertNull(priority(Msg.Note("k", "a.b", "A", "t", "x", false, false)))
    }

    private fun services(pkg: String = OWN_PACKAGE, project: String = "p1") =
        """{"project_info":{"project_id":"$project"},"client":[{"client_info":{"android_client_info":{"package_name":"$pkg"}}}]}"""

    private fun account(project: String = "p1") = """{
        "type": "service_account", "project_id": "$project",
        "client_email": "a@b", "private_key": "-----BEGIN-----\\nabc\\n-----END-----\\n"
    }"""

    @Test fun acceptsTheTwoSetupFilesOnOneLine() {
        for ((kind, text) in listOf(SetupFile.SERVICES to services(), SetupFile.ACCOUNT to account())) {
            val ok = checkSetupFile(kind, text, null) as FileCheck.Ok
            assertEquals("p1", ok.projectId)
            assertFalse(ok.json.contains('\n')) // a single line survives any paste field
        }
        assertTrue(checkSetupFile(SetupFile.ACCOUNT, account(), "p1") is FileCheck.Ok)
    }

    @Test fun saysWhatIsWrongWithASetupFile() {
        fun problem(kind: SetupFile, text: String, project: String? = null) =
            (checkSetupFile(kind, text, project) as FileCheck.Bad).problem
        assertEquals(FileProblem.WRONG_FILE, problem(SetupFile.SERVICES, account()))
        assertEquals(FileProblem.WRONG_FILE, problem(SetupFile.ACCOUNT, services()))
        assertEquals(FileProblem.WRONG_FILE, problem(SetupFile.ACCOUNT, "not json"))
        assertEquals(FileProblem.NO_APP, problem(SetupFile.SERVICES, services(pkg = "com.other")))
        assertEquals(FileProblem.OTHER_PROJECT, problem(SetupFile.ACCOUNT, account("p2"), "p1"))
    }

    @Test fun groupsHistoryIntoConversationsNewestFirst() {
        fun row(id: String, title: String, text: String, at: Long, canReply: Boolean = true) =
            entry(Msg.Note(id, "p.msg", "Messenger", title, text, canReply), at)
        val rows = listOf(
            replyEntry("k1", "r2", "old style", 50), // from before replies kept their title
            row("k2", "Nam", "hi", 40, canReply = false),
            replyEntry("k1", "r1", "dạ", 30, "Lan"),
            row("k1", "Lan", "ăn chưa", 20),
            row("k1", "Lan", "ê", 10),
        )
        val chats = conversations(rows)
        assertEquals(listOf("Lan", "Nam"), chats.map { it.title })
        assertEquals(listOf("old style", "dạ", "ăn chưa", "ê"), chats[0].rows.map { it.getString("text") })
        assertEquals("ăn chưa", chats[0].replyTo!!.getString("text"))
        assertNull(chats[1].replyTo)
        assertEquals("Messenger", chats[1].app)
    }

    @Test fun repliesWhoseMessageIsGoneStillShow() {
        val chats = conversations(listOf(replyEntry("k9", "r9", "alo", 5, "Mai")))
        assertEquals("Mai", chats.single().title)
        assertNull(chats.single().replyTo)
    }

    @Test fun rememberedReplyButtonsNeverPointAtAnotherChat() {
        val cache = ReplyCache<String>(2)
        cache.put("k1", "Lan", listOf("intentA", "watchA"))
        assertEquals(listOf("intentA", "watchA"), cache.get("k1", "Lan"))
        assertEquals(emptyList<String>(), cache.get("k1", "Nam"))
        // The app reused one of the buttons for someone else: the old chat must not use any of them.
        cache.put("k2", "Nam", listOf("watchA"))
        assertEquals(emptyList<String>(), cache.get("k1", "Lan"))
        assertEquals(listOf("watchA"), cache.get("k2", "Nam"))
        // Oldest goes first when full; using a chat again keeps it.
        cache.put("k3", "Mai", listOf("intentB"))
        cache.put("k2", "Nam", listOf("watchA"))
        cache.put("k4", "Hà", listOf("intentC"))
        assertEquals(emptyList<String>(), cache.get("k3", "Mai"))
        assertEquals(listOf("watchA"), cache.get("k2", "Nam"))
    }

    @Test fun anUnconfirmedReplyIsNotCalledSent() {
        val key = ByteArray(32) { 1 }
        for (confirmed in listOf(true, false)) {
            val result = Msg.Result("r", true, "x", confirmed)
            assertEquals(result, open(seal(result, key), key))
        }
        assertEquals(ReplyState.UNCONFIRMED, replyState("passed", 0, 1))
    }

    @Test fun onlyRepliesThatMayNotHaveArrivedCanBeSentAgain() {
        assertEquals(listOf("failed", "passed"), listOf("sending", "server", "sent", "failed", "passed").filter(::canResend))
    }

    @Test fun avatarsShowTheFirstAndLastInitial() {
        assertEquals("LA", initials("Lan Anh"))
        assertEquals("NĐ", initials("Nhóm gia đình"))
        assertEquals("M", initials("minh.tran"))
        assertEquals("B", initials("🎉 (Bố) 🎉"))
        assertEquals("", initials("🎉"))
        assertEquals("", initials(""))
    }

    @Test fun messagesSentTogetherShareOneTime() {
        fun row(at: Long) = entry(Msg.Note("k", "p", "A", "Lan", "x", true), at)
        assertTrue(endsRun(row(0), null))
        assertFalse(endsRun(row(0), row(60_000)))
        assertTrue(endsRun(row(0), row(6 * 60_000)))
        assertTrue(endsRun(row(0), replyEntry("k", "r", "x", 1_000, "Lan")))
    }

    @Test fun aGroupIsOneChatWhoeverWrites() {
        // Android itself puts "group: sender" in the title of a group message.
        assertEquals(ChatText("Family", "Mom: hi"), chatText("Family", "Family: Mom", "hi"))
        assertEquals(ChatText("Family", "hi"), chatText("Family", "Family", "hi"))
        assertEquals(ChatText("Lan", "hi"), chatText(null, "Lan", "hi"))
        assertEquals(ChatText("Lan", "hi"), chatText("", "Lan", "hi"))
    }

    @Test fun theSameWordsSentLaterAreANewMessage() {
        val once = addEntry(JSONArray(), entry(note, 1_000), 10)
        assertEquals(1, addEntry(once, entry(note, 31_000), 10).length()) // delivered twice
        assertEquals(2, addEntry(once, entry(note, 3_600_000), 10).length())
    }

    @Test fun aMissedCallDoesNotStopReplies() {
        val rows = listOf(
            entry(Msg.Note("call", "p", "A", "Lan", "Missed call", false, true), 2),
            entry(Msg.Note("chat", "p", "A", "Lan", "hi", true), 1),
        )
        assertEquals("chat", conversations(rows).single().replyTo!!.getString("id"))
    }

    @Test fun deletingAChatTakesItsRepliesAndNothingElse() {
        fun row(id: String, pkg: String, title: String, at: Long) = entry(Msg.Note(id, pkg, "A", title, "x$at", true), at)
        val list = JSONArray(listOf(
            row("k1", "p.msg", "Lan", 1), replyEntry("k1", "r1", "old style", 2), row("k2", "p.msg", "Nam", 3),
            row("k3", "p.zalo", "Lan", 4), row("k1", "p.msg", "Lan", 5), replyEntry("k1", "r2", "dạ", 6, "Lan"), replyEntry("k2", "r3", "ừ", 7, "Nam"),
        ))
        val key = conversations((list.length() - 1 downTo 0).map { list.getJSONObject(it) }).first { it.pkg == "p.msg" && it.title == "Lan" }.key
        val left = withoutChat(list, key)
        assertEquals(listOf(3L, 4L, 7L), (0 until left.length()).map { left.getJSONObject(it).getLong("at") })
        assertEquals(7, withoutChat(list, "nobody").length())
    }

    @Test fun aConnectionCheckNamesTheFirstBrokenLeg() {
        assertNull(fault(200, back = true))
        assertEquals(Fault.PHONE, fault(200, back = false)) // accepted by Google, never came back
        assertEquals(Fault.PHONE, fault(410, back = false)) // Google no longer knows this phone
        assertEquals(Fault.GOOGLE, fault(502, back = false))
        assertEquals(Fault.SERVER, fault(null, back = false))
    }

    @Test fun bothPhonesFindTheSameInboxAndNobodyElse() {
        val key = ByteArray(32) { 1 }
        assertEquals(boxOf(key), boxOf(key.copyOf()))
        assertFalse(boxOf(key) == boxOf(ByteArray(32) { 2 }))
        assertTrue(boxOf(key).matches(Regex("[A-Za-z0-9_-]{43}"))) // the server takes up to 64
        assertFalse(boxOf(key).contains(Base64.getUrlEncoder().withoutPadding().encodeToString(key)))
    }

    @Test fun aMessageIsTakenOnce() {
        val a = "a".repeat(16)
        val b = "b".repeat(16)
        val once = withSeen("", a + "payload", 2)!!
        assertNull(withSeen(once, a + "payload", 2))
        val full = withSeen(withSeen(once, b, 2)!!, "c".repeat(16), 2)!!
        assertNull(withSeen(full, b, 2))
        assertNotNull(withSeen(full, a, 2)) // the oldest is forgotten
    }

    @Test fun inboxAnswerIsRead() {
        assertEquals(listOf(Mail(3, "p", 9)), parseMail("""{"mail":[{"n":3,"payload":"p","age":9}]}"""))
        for (bad in listOf("", "{}", "[]", """{"mail":[{"n":3}]}""")) assertNull(bad, parseMail(bad))
    }

    @Test fun whatWasReadOnTheSenderMeanwhileStaysQuiet() {
        val note = Msg.Note("k1", "p", "A", "Lan", "x", true)
        val list = listOf(note, note.copy(id = "k2"), Msg.Gone("k1"), note.copy(text = "y"))
        assertEquals(listOf(true, false, false, false), list.indices.map { goneLater(list, it) })
    }

    @Test
    fun readsTheListOfAppsHyperOsLeavesAlone() {
        assertEquals(setOf("com.android.vending", "a.b"), parseApps("com.android.vending, a.b,,"))
        assertEquals(emptySet<String>(), parseApps(""))
    }
}
