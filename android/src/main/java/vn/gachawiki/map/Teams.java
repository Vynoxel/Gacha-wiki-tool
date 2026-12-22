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

    /** One place in a team. want: who the team asks for; id: who fills it (another character when substituted, 0 when nobody can). */
    static final class Slot {
        final int want;
        int id;
        Slot(int want, int id) { this.want = want; this.id = id; }
        boolean missing() { return id == 0; }
        boolean substituted() { return id != 0 && id != want; }
    }

    static final class Team {
        String tier;
        final List<Slot> slots = new ArrayList<>(); // first one is the core
        int missing, subs;
    }

    static List<Team> all(JSONObject wiki, String tier) {
        List<Team> out = new ArrayList<>();
        JSONArray teams = wiki.optJSONArray("teams");
        for (int t = 0; t < teams.length(); t++) {
            if (!teams.optJSONObject(t).optString("tier").equals(tier)) continue;
            Team team = new Team();
            team.tier = tier;
            JSONArray m = teams.optJSONObject(t).optJSONArray("m");
            for (int i = 0; i < m.length(); i++) {
                int id = m.optJSONObject(i).optJSONArray("ids").optInt(0);
                team.slots.add(new Slot(id, id));
            }
            out.add(team);
        }
        return out;
    }

    /** owned: character id -> level (0 = unknown). Teams this roster can field, best first. */
    static List<Team> suggest(JSONObject wiki, Map<Integer, Integer> owned, int limit) {
        Map<Integer, JSONObject> chars = new HashMap<>();
        JSONArray cs = wiki.optJSONArray("characters");
        for (int i = 0; i < cs.length(); i++) chars.put(cs.optJSONObject(i).optInt("id"), cs.optJSONObject(i));

        List<Team> ranked = new ArrayList<>();
        JSONArray teams = wiki.optJSONArray("teams");
        for (int t = 0; t < teams.length(); t++) {
            Team team = new Team();
            team.tier = teams.optJSONObject(t).optString("tier");
            JSONArray m = teams.optJSONObject(t).optJSONArray("m");
            if (ownedId(m.optJSONObject(0).optJSONArray("ids"), owned) == null) continue; // no core, no team
            Set<Integer> used = new HashSet<>();
            for (int i = 0; i < m.length(); i++) {
                JSONArray ids = m.optJSONObject(i).optJSONArray("ids");
                Integer id = ownedId(ids, owned);
                team.slots.add(new Slot(id == null ? ids.optInt(0) : id, id == null ? 0 : id));
                if (id != null) used.add(id);
            }
            for (Slot s : team.slots) {
                if (!s.missing()) continue;
                JSONObject want = chars.get(s.want);
                Integer sub = bestSameElement(want == null ? "" : want.optString("e"), owned, used, chars);
                if (sub == null) { team.missing++; continue; }
                s.id = sub;
                used.add(sub);
                team.subs++;
            }
            if (team.missing > 1 || team.missing + team.subs > 2) continue; // past that it is no longer the same team
            ranked.add(team);
        }
        ranked.sort((a, b) -> a.missing != b.missing ? a.missing - b.missing : a.subs != b.subs ? a.subs - b.subs : tierRank(a.tier) - tierRank(b.tier));
        return ranked.subList(0, Math.min(limit, ranked.size()));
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
