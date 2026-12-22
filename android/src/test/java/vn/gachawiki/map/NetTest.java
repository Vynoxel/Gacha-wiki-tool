package vn.gachawiki.map;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class NetTest {
    // must match tools/build_offline.py path_for(), or the offline pack is never found
    @Test public void assetKeyMatchesOfflinePackBuilder() throws Exception {
        assertEquals("net/" + "071640e4de1eb6ccf9af752fbeee948353d3554d", Net.assetKey("https://enka.network/ui/UI_AvatarIcon_Xiangling.png"));
    }
}
