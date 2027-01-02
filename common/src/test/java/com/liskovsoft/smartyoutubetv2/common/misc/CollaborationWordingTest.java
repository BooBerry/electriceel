package com.liskovsoft.smartyoutubetv2.common.misc;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CollaborationWordingTest {
    /**
     * The language asked for -> the channel on the card of o-7Fvkq-Nug, a video of Sidemen and CORE, in TV's search (2027-01-01)
     */
    private static final String[][] CARDS = {
            {"en-US", "Sidemen and CORE"},
            {"hr", "Sidemen i CORE"},
            {"uk-UA", "Sidemen і CORE"},
            {"ru-RU", "Sidemen и CORE"},
            {"az-AZ", "Sidemen və CORE"},
            {"hy", "Sidemen և CORE"},
            {"sr", "Sidemen и CORE"},
            {"pl", "Sidemen i CORE"},
            {"et-EE", "Sidemen ja CORE"},
            {"de-DE", "Sidemen und CORE"},
            {"bg", "Sidemen и CORE"},
            {"ro", "Sidemen și CORE"},
            {"sv", "Sidemen och CORE"},
            {"fi", "Sidemen ja CORE"},
            {"lv", "Sidemen un CORE"},
            {"fr", "Sidemen et CORE"},
            {"hu", "Sidemen és CORE"},
            {"nl", "Sidemen en CORE"},
            {"nb", "Sidemen og CORE"},
            {"cs", "Sidemen a\u00a0CORE"},
            {"it", "Sidemen e CORE"},
            {"da", "Sidemen og CORE"},
            {"lt", "Sidemen ir CORE"},
            {"mo", "Sidemen și CORE"},
            {"sk", "Sidemen a\u00a0CORE"},
            {"sl", "Sidemen in CORE"},
            {"es", "Sidemen y CORE"},
            {"el-GR", "Sidemen και CORE"},
            {"pt-PT", "Sidemen e CORE"},
            {"pt-BR", "Sidemen e CORE"},
            {"ar", "\u202bSidemen وCORE"},
            {"hi", "Sidemen और CORE"},
            {"bn", "Sidemen এবং CORE"},
            {"he", "\u202bSidemen ו-CORE"},
            {"vi-VN", "Sidemen và CORE"},
            {"te", "Sidemen, CORE"},
            {"zh-CN", "Sidemen和CORE"},
            {"zh-TW", "Sidemen和CORE"},
            {"id", "Sidemen dan CORE"},
            {"ms", "Sidemen dan CORE"},
            {"ja", "Sidemen、CORE"},
            {"ko", "Sidemen 및 CORE"},
            {"ca-ES", "Sidemen i CORE"},
            {"gl-ES", "Sidemen e CORE"},
            {"sq", "Sidemen dhe CORE"},
            {"ka-GE", "Sidemen და CORE"},
            {"be", "Sidemen і CORE"},
            {"fa", "\u202bSidemen و CORE"},
            {"th", "Sidemen และ CORE"},
            {"af", "Sidemen en CORE"},
            {"am", "Sidemen እና CORE"},
            {"as", "Sidemen আৰু CORE"},
            {"bs", "Sidemen i CORE"},
            {"en-GB", "Sidemen and CORE"},
            {"es-419", "Sidemen y CORE"},
            {"es-US", "Sidemen y CORE"},
            {"es-MX", "Sidemen y CORE"},
            {"eu", "Sidemen eta CORE"},
            {"fil", "Sidemen at CORE"},
            {"fr-CA", "Sidemen et CORE"},
            {"gu", "Sidemen અને CORE"},
            {"is", "Sidemen og CORE"},
            {"kk", "Sidemen және CORE"},
            {"km", "Sidemen និង CORE"},
            {"kn", "Sidemen ಮತ್ತು CORE"},
            {"ky", "Sidemen жана CORE"},
            {"lo", "Sidemen ແລະ CORE"},
            {"mk", "Sidemen и CORE"},
            {"ml", "Sidemen, CORE എന്നിവ"},
            {"mn", "Sidemen ба CORE"},
            {"mr", "Sidemen आणि CORE"},
            {"my", "Sidemen နှင့် CORE"},
            {"ne", "Sidemen र CORE"},
            {"no", "Sidemen og CORE"},
            {"or", "Sidemen ଏବଂ CORE"},
            {"pa", "Sidemen ਅਤੇ CORE"},
            {"si", "Sidemen සහ CORE"},
            {"sw", "Sidemen na CORE"},
            {"ta", "Sidemen மற்றும் CORE"},
            {"ur", "\u202bSidemen اور CORE"},
            {"uz", "Sidemen va CORE"},
            {"zh-HK", "「Sidemen」及「CORE」"},
            {"zu", "I-Sidemen ne-CORE"},
            {"pt", "Sidemen e CORE"}
    };

    /**
     * As {@link #CARDS}, of kkTz5ZPNZdA: a video of colinfurze and two more
     */
    private static final String[][] CARDS_OF_THREE = {
            {"hr", "colinfurze i još 2"},
            {"uk-UA", "colinfurze і ще 2"},
            {"ru-RU", "colinfurze и ещё 2"},
            {"az-AZ", "colinfurze və 2 sair"},
            {"hy", "colinfurze ու ևս 2-ը"},
            {"sr", "colinfurze и још 2"},
            {"pl", "colinfurze i jeszcze\u00a02"},
            {"et-EE", "colinfurze ja veel 2"},
            {"de-DE", "colinfurze und 2\u00a0weitere"},
            {"bg", "colinfurze и още 2"},
            {"ro", "colinfurze și încă 2"},
            {"sv", "colinfurze och 2 till"},
            {"fi", "colinfurze ja 2 muuta"},
            {"lv", "colinfurze un vēl 2"},
            {"fr", "colinfurze et 2\u00a0autre(s)"},
            {"hu", "colinfurze és további 2"},
            {"nl", "colinfurze en nog 2"},
            {"nb", "colinfurze og 2\u00a0til"},
            {"cs", "colinfurze a\u00a0 další (2)"},
            {"it", "colinfurze e altri 2"},
            {"da", "colinfurze og 2 mere"},
            {"lt", "colinfurze ir dar 2"},
            {"mo", "colinfurze și încă 2"},
            {"sk", "colinfurze a\u00a0ďalšie kanály (2)"},
            {"sl", "colinfurze in še toliko drugih: 2"},
            {"es", "colinfurze y 2 más"},
            {"el-GR", "colinfurze και 2 ακόμη"},
            {"pt-PT", "colinfurze e mais 2"},
            {"pt-BR", "colinfurze e mais 2"},
            {"ar", "\u202bcolinfurze و2 من المتعاونين الآخرين"},
            {"tr", "colinfurze ve 2 diğer kanal"},
            {"hi", "colinfurze और 2 अन्य चैनल"},
            {"bn", "colinfurze এবং আরও 2টি"},
            {"he", "\u202bcolinfurze ועוד 2"},
            {"vi-VN", "colinfurze và 2 người khác"},
            {"te", "colinfurze, మరో 2"},
            {"zh-CN", "colinfurze以及另外 2 位联合创作者"},
            {"zh-TW", "colinfurze和2"},
            {"id", "colinfurze dan 2 lainnya"},
            {"ms", "colinfurze dan 2 lagi"},
            {"ja", "colinfurze、他 2 チャンネル"},
            {"ko", "colinfurze 외 2명"},
            {"ca-ES", "colinfurze i 2 més"},
            {"gl-ES", "colinfurze e 2 máis"},
            {"sq", "colinfurze dhe 2 të tjerë"},
            {"ka-GE", "colinfurze და 2 სხვა"},
            {"be", "colinfurze і яшчэ 2"},
            {"fa", "\u202bcolinfurze و 2 مورد دیگر"},
            {"th", "colinfurze และอีก 2 ช่อง"},
            {"af", "colinfurze en nog 2"},
            {"am", "colinfurze እና 2 ተጨማሪ"},
            {"as", "colinfurze আৰু আন 2 গৰাকী"},
            {"bs", "colinfurze i još 2"},
            {"eu", "colinfurze eta beste 2"},
            {"fil", "colinfurze at 2 pa"},
            {"gu", "colinfurze અને વધુ 2"},
            {"is", "colinfurze og 2 í viðbót"},
            {"kk", "colinfurze және тағы 2"},
            {"km", "colinfurze និង 2 ទៀត"},
            {"kn", "colinfurze ಮತ್ತು ಇನ್ನೂ 2"},
            {"ky", "colinfurze жана дагы 2"},
            {"lo", "colinfurze ແລະ ອີກ 2 ຊ່ອງ"},
            {"mk", "colinfurze и уште 2"},
            {"ml", "colinfurze എന്നതും മറ്റ് 2 എണ്ണവും"},
            {"mn", "colinfurze ба дахин 2"},
            {"mr", "colinfurze आणि 2 आणखी बरेच काही"},
            {"my", "colinfurze နှင့် နောက်ထပ် 2 ဦး"},
            {"ne", "colinfurze  र अन्य 2 वटा च्यानलहरू"},
            {"or", "colinfurze ଏବଂ 2 ଅଧିକ"},
            {"pa", "colinfurze ਅਤੇ 2 ਹੋਰ"},
            {"si", "colinfurze සහ තව 2"},
            {"sr-Latn", "colinfurze i još 2"},
            {"sw", "colinfurze na 2 na wengine"},
            {"ta", "colinfurze, மேலும் 2"},
            {"ur", "\u202bcolinfurze اور 2 مزید"},
            {"uz", "colinfurze va 2 ta"},
            {"zh-HK", "「colinfurze」及另外 2 個頻道"},
            {"zu", "I-colinfurze nokunye okungu-2"}
    };

    @Test
    public void bothChannelsAreFoundInEachLanguage() {
        for (String[] card : CARDS) {
            assertEquals(card[0], Collections.singletonList(Arrays.asList("Sidemen", "CORE")), split(card[0], card[1]));
        }
    }

    /**
     * The other side is no name, e.g. "2 more"
     */
    @Test
    public void firstChannelOfThreeIsFoundInEachLanguage() {
        for (String[] card : CARDS_OF_THREE) {
            List<List<String>> sides = split(card[0], card[1]);

            // Swahili has its word twice: "X na 2 na wengine"
            assertEquals(card[0], "sw".equals(card[0]) ? 2 : 1, sides.size());
            assertEquals(card[0], "colinfurze", sides.get(0).get(0));
        }
    }

    /**
     * The system's language may come with its script and region
     */
    @Test
    public void systemTagsHaveTheirLanguagesWording() {
        List<List<String>> expected = Collections.singletonList(Arrays.asList("Sidemen", "Nick DiGiovanni"));

        assertEquals(expected, split("zh-Hant-HK", "「Sidemen」及「Nick DiGiovanni」"));
        assertEquals(expected, split("zh-Hant-TW", "Sidemen和Nick DiGiovanni"));
        assertEquals(expected, split("sr-Latn-RS", "Sidemen i Nick DiGiovanni"));
        assertEquals(expected, split("en-AU", "Sidemen and Nick DiGiovanni"));
        // None and one YouTube doesn't have: English
        assertEquals(expected, split(null, "Sidemen and Nick DiGiovanni"));
        assertEquals(expected, split("tjl", "Sidemen and Nick DiGiovanni"));
    }

    @Test
    public void onlyTheWordingOfTheLanguageIsLookedFor() {
        assertTrue(split("en", "Sidemen und CORE").isEmpty());
        assertTrue(split("de", "Dan and Phil").isEmpty());
        assertTrue(split("cs", "Once an Hour").isEmpty());
        assertTrue(split("zh-HK", "Sidemen及CORE").isEmpty());
        assertTrue(split("de", "Bundesliga").isEmpty());
        assertTrue(split("de", null).isEmpty());
        assertTrue(split("de", "").isEmpty());
        assertTrue(split("zh-HK", "「").isEmpty());
    }

    /**
     * A name's own "and"
     */
    @Test
    public void eachAndIsSplit() {
        assertEquals(Arrays.asList(Arrays.asList("Kind", "Kegel und CORE"), Arrays.asList("Kind und Kegel", "CORE")),
                split("de", "Kind und Kegel und CORE"));
    }

    private static List<List<String>> split(String language, String author) {
        List<List<String>> result = new ArrayList<>();

        for (String[] sides : CollaborationWording.get(language).split(author)) {
            result.add(Arrays.asList(sides));
        }

        return result;
    }
}
