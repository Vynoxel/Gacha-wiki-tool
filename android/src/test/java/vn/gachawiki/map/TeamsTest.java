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

    static int id(JSONObject w, String name) throws Exception { return own(w, name).keySet().iterator().next(); }

    @Test public void substitutesSameElementAndRanksCompleteTeamsFirst() throws Exception {
        JSONObject w = wiki();
        int xl = id(w, "Xiangling"), xq = id(w, "Xingqiu"), bar = id(w, "Barbara");
        List<Teams.Team> s = Teams.suggest(w, own(w, "Xiangling", "Bennett", "Sucrose", "Barbara", "Kaeya", "Fischl"), 30);
        assertTrue(s.stream().anyMatch(t -> t.slots.get(0).id == xl && t.subs == 1 && t.missing == 0
                && t.slots.stream().anyMatch(x -> x.want == xq && x.id == bar && x.substituted())));
        s = Teams.suggest(w, own(w, "Xiangling", "Bennett", "Sucrose", "Xingqiu"), 30);
        assertEquals(0, s.get(0).missing + s.get(0).subs); // the complete National team
        for (int i = 1; i < s.size(); i++) assertTrue(s.get(i - 1).missing <= s.get(i).missing);
    }

    @Test public void neverUsesACharacterTwiceAndKeepsFourPlaces() throws Exception {
        JSONObject w = wiki();
        for (Teams.Team t : Teams.suggest(w, own(w, "Xiangling", "Bennett", "Sucrose", "Barbara", "Kaeya", "Fischl", "Xingqiu"), 99)) {
            assertEquals(4, t.slots.size());
            assertEquals(4 - t.missing, t.slots.stream().filter(x -> !x.missing()).map(x -> x.id).distinct().count());
        }
    }

    @Test public void skipsTeamsWithoutTheirCore() throws Exception {
        JSONObject w = wiki();
        int vesna = id(w, "Vesna"); // has every Vesna support but not Vesna herself
        for (Teams.Team t : Teams.suggest(w, own(w, "Odette", "Vodyanitsa", "Sucrose"), 99)) assertTrue(t.slots.get(0).want != vesna);
    }

    @Test public void readsEnkaShowcase() throws Exception {
        JSONObject body = new JSONObject("{\"playerInfo\":{\"showAvatarInfoList\":[{\"avatarId\":10000023,\"level\":90}]}}");
        assertEquals(Integer.valueOf(90), Teams.ownedFromEnka(body).get(10000023));
    }
}
