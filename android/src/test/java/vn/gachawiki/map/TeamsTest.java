package vn.gachawiki.map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class TeamsTest {
    static JSONObject wiki() throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Paths.get("src/main/assets/wiki.json")), "UTF-8"));
    }

    static Map<Integer, Integer> own(JSONObject wiki, String... names) throws Exception {
        Map<String, Integer> id = new HashMap<>();
        JSONArray cs = wiki.getJSONArray("characters");
        for (int i = 0; i < cs.length(); i++) id.put(cs.getJSONObject(i).getString("n"), cs.getJSONObject(i).getInt("id"));
        Map<Integer, Integer> owned = new HashMap<>();
        for (String n : names) owned.put(id.get(n), 80);
        return owned;
    }

    @Test public void substitutesSameElementAndRanksCompleteTeamsFirst() throws Exception {
        JSONObject w = wiki();
        List<String> s = Teams.suggest(w, own(w, "Xiangling", "Bennett", "Sucrose", "Barbara", "Kaeya", "Fischl"), 30);
        assertTrue(String.join("\n", s), s.stream().anyMatch(x -> x.contains("Đội Quốc Gia") && x.contains("Xingqiu → Barbara")));
        s = Teams.suggest(w, own(w, "Xiangling", "Bennett", "Sucrose", "Xingqiu"), 30);
        assertTrue(s.get(0), s.get(0).startsWith("✅")); // complete teams rank first
        assertTrue(String.join("\n", s), s.stream().anyMatch(x -> x.startsWith("✅") && x.contains("Đội Quốc Gia")));
        for (int i = 1; i < s.size(); i++) // never a complete team after an incomplete one
            assertTrue(s.get(i), !(s.get(i).startsWith("✅") && !s.get(i - 1).startsWith("✅")));
    }

    @Test public void skipsTeamsWithoutTheirCore() throws Exception {
        JSONObject w = wiki();
        // has every Vesna support but not Vesna herself
        for (String s : Teams.suggest(w, own(w, "Odette", "Vodyanitsa", "Sucrose"), 10)) assertTrue(s, !s.contains("Vesna"));
    }

    @Test public void readsEnkaShowcase() throws Exception {
        JSONObject body = new JSONObject("{\"playerInfo\":{\"showAvatarInfoList\":[{\"avatarId\":10000023,\"level\":90}]}}");
        assertEquals(Integer.valueOf(90), Teams.ownedFromEnka(body).get(10000023));
    }
}
