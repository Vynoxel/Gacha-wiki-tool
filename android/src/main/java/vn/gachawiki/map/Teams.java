package vn.gachawiki.map;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Ranks meta teams against the characters a player owns. Pure Java + org.json so it runs off-device too. */
final class Teams {
    static final int TRAVELER_A = 10000005, TRAVELER_B = 10000007; // every account has the Traveler

    /** owned: character id -> level. Returns readable suggestions, best first. */
    static List<String> suggest(JSONObject wiki, Map<Integer, Integer> owned, int limit) {
        Map<Integer, JSONObject> chars = new HashMap<>();
        JSONArray cs = wiki.optJSONArray("characters");
        for (int i = 0; i < cs.length(); i++) chars.put(cs.optJSONObject(i).optInt("id"), cs.optJSONObject(i));

        List<Object[]> ranked = new ArrayList<>(); // {missing, substituted, tierRank, text}
        JSONArray teams = wiki.optJSONArray("teams");
        for (int t = 0; t < teams.length(); t++) {
            JSONObject team = teams.optJSONObject(t);
            JSONArray m = team.optJSONArray("m");
            Set<Integer> used = new HashSet<>();
            List<JSONObject> lacking = new ArrayList<>();
            StringBuilder have = new StringBuilder(), fix = new StringBuilder();
            if (ownedId(m.optJSONObject(0).optJSONArray("ids"), owned) == null) continue; // first member is the core: no core, no team
            for (int i = 0; i < m.length(); i++) {
                JSONObject mem = m.optJSONObject(i);
                Integer id = ownedId(mem.optJSONArray("ids"), owned);
                if (id == null) { lacking.add(mem); continue; }
                used.add(id);
                have.append(have.length() > 0 ? ", " : "").append(mem.optString("n")).append(level(owned, id));
            }
            int missing = 0, subs = 0;
            for (JSONObject mem : lacking) {
                JSONObject want = chars.get(mem.optJSONArray("ids").optInt(0));
                String element = want == null ? "" : want.optString("e");
                Integer sub = bestSameElement(element, owned, used, chars);
                if (sub == null) { missing++; fix.append("\n   ✗ Thiếu ").append(mem.optString("n")).append(" (").append(element).append(")"); continue; }
                subs++;
                used.add(sub);
                fix.append("\n   ↻ Thay ").append(mem.optString("n")).append(" → ").append(chars.get(sub).optString("n"))
                        .append(level(owned, sub)).append(" (cùng ").append(element).append(")");
            }
            if (missing > 1 || missing + subs > 2) continue; // past that it is no longer the meta team
            String head = (missing == 0 && subs == 0 ? "✅ " : missing == 0 ? "🟡 " : "🔸 ") + team.optString("tier") + " · " + team.optString("name");
            ranked.add(new Object[]{missing, subs, tierRank(team.optString("tier")), head + "\n   Có: " + (have.length() == 0 ? "—" : have) + fix});
        }
        ranked.sort((a, b) -> {
            for (int i = 0; i < 3; i++) if (!a[i].equals(b[i])) return (Integer) a[i] - (Integer) b[i];
            return 0;
        });
        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, ranked.size()); i++) out.add((String) ranked.get(i)[3]);
        return out;
    }

    static Integer ownedId(JSONArray ids, Map<Integer, Integer> owned) {
        for (int i = 0; i < ids.length(); i++) {
            int id = ids.optInt(i);
            if (owned.containsKey(id) || id == TRAVELER_A || id == TRAVELER_B) return id;
        }
        return null;
    }

    static Integer bestSameElement(String element, Map<Integer, Integer> owned, Set<Integer> used, Map<Integer, JSONObject> chars) {
        Integer best = null;
        for (Map.Entry<Integer, Integer> e : owned.entrySet()) {
            JSONObject c = chars.get(e.getKey());
            if (c == null || used.contains(e.getKey()) || element.isEmpty() || !element.equals(c.optString("e"))) continue;
            if (best == null || e.getValue() > owned.get(best)) best = e.getKey();
        }
        return best;
    }

    static String level(Map<Integer, Integer> owned, int id) {
        Integer lv = owned.get(id);
        return lv == null || lv == 0 ? "" : " Lv" + lv; // 0: marked "Tôi có", level unknown
    }

    static int tierRank(String tier) { return "SS".equals(tier) ? 0 : "S".equals(tier) ? 1 : "A".equals(tier) ? 2 : 3; }

    /** Enka.Network /api/uid/{uid} body -> id -> level of showcased characters. */
    static Map<Integer, Integer> ownedFromEnka(JSONObject body) {
        Map<Integer, Integer> owned = new HashMap<>();
        JSONArray show = body.optJSONObject("playerInfo").optJSONArray("showAvatarInfoList");
        if (show != null) for (int i = 0; i < show.length(); i++)
            owned.put(show.optJSONObject(i).optInt("avatarId"), show.optJSONObject(i).optInt("level"));
        return owned;
    }
}
