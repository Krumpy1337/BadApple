package com.krumpy1337.badapple.Local.Social;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lightweight per-player localization for Lobby hotbar items and the My Profile hub.
 */
public final class LocaleManager {
    public record LanguageOption(String code, String displayName, String badge) {}

    public static final List<LanguageOption> LANGUAGES = List.of(
            new LanguageOption("en", "English", "EN"),
            new LanguageOption("es", "Español", "ES"),
            new LanguageOption("fr", "Français", "FR"),
            new LanguageOption("de", "Deutsch", "DE"),
            new LanguageOption("ja", "日本語", "JA"),
            new LanguageOption("zh", "中文", "ZH")
    );

    private static final Map<String, Map<String, String>> DICT = new LinkedHashMap<>();

    static {
        Map<String, String> en = new LinkedHashMap<>();
        en.put("hotbar.collectibles", "§dCollectibles & Companions");
        en.put("hotbar.collectibles.lore", "§7Right-click for Hats, Outfits, Gadgets & Pets");
        en.put("hotbar.myprofile", "§bMy Profile");
        en.put("hotbar.myprofile.lore", "§7Right-click for Quests, Friends, Guild & Stats");
        en.put("hotbar.selector", "§aServer Selector");
        en.put("hotbar.selector.lore", "§7Right-click to choose a realm");
        en.put("hotbar.store", "§eRank Store & Perks");
        en.put("hotbar.store.lore", "§7Right-click to view Ranks & Upgrades");
        en.put("hotbar.prefs", "§bPreferences");
        en.put("hotbar.prefs.lore", "§7Right-click to change preferences");
        en.put("menu.profile.title", "§8My Profile & Social Hub");
        en.put("profile.quests", "§dQuest Trees & Storylines");
        en.put("profile.achievements", "§6Achievements & Milestones");
        en.put("profile.collectibles", "§5Collectibles & Lobby Appearance");
        en.put("profile.store", "§aRank Store & Perks");
        en.put("profile.socials", "§bSocial Media Links");
        en.put("profile.standing", "§eAccount Standing & History");
        en.put("profile.language", "§3Language / Idioma / 言語");
        en.put("profile.friends", "§aFriends List");
        en.put("profile.party", "§dParty Manager");
        en.put("profile.guild", "§6Guild / Clan Hub");
        en.put("msg.language_set", "§aLanguage updated to §e{lang}§a!");
        DICT.put("en", en);

        Map<String, String> es = new LinkedHashMap<>();
        es.put("hotbar.collectibles", "§dColeccionables y Mascotas");
        es.put("hotbar.collectibles.lore", "§7Clic derecho para Sombreros, Trajes y Mascotas");
        es.put("hotbar.myprofile", "§bMi Perfil");
        es.put("hotbar.myprofile.lore", "§7Clic derecho para Misiones, Amigos y Gremio");
        es.put("hotbar.selector", "§aSelector de Servidores");
        es.put("hotbar.selector.lore", "§7Clic derecho para elegir un reino");
        es.put("hotbar.store", "§eTienda de Rangos");
        es.put("hotbar.store.lore", "§7Clic derecho para ver Rangos y Beneficios");
        es.put("hotbar.prefs", "§bPreferencias");
        es.put("hotbar.prefs.lore", "§7Clic derecho para cambiar preferencias");
        es.put("menu.profile.title", "§8Mi Perfil y Centro Social");
        es.put("profile.quests", "§dÁrbol de Misiones");
        es.put("profile.achievements", "§6Logros y Metas");
        es.put("profile.collectibles", "§5Coleccionables y Apariencia");
        es.put("profile.store", "§aTienda de Rangos");
        es.put("profile.socials", "§bRedes Sociales");
        es.put("profile.standing", "§eEstado de Cuenta e Historial");
        es.put("profile.language", "§3Idioma: Español");
        es.put("profile.friends", "§aLista de Amigos");
        es.put("profile.party", "§dGrupo (Party)");
        es.put("profile.guild", "§6Gremio / Clan");
        es.put("msg.language_set", "§a¡Idioma actualizado a §e{lang}§a!");
        DICT.put("es", es);

        Map<String, String> fr = new LinkedHashMap<>();
        fr.put("hotbar.collectibles", "§dObjets & Compagnons");
        fr.put("hotbar.collectibles.lore", "§7Clic droit pour Chapeaux, Tenues & Familiers");
        fr.put("hotbar.myprofile", "§bMon Profil");
        fr.put("hotbar.myprofile.lore", "§7Clic droit pour Quêtes, Amis & Guilde");
        fr.put("hotbar.selector", "§aSélecteur de Serveurs");
        fr.put("hotbar.selector.lore", "§7Clic droit pour choisir un royaume");
        fr.put("hotbar.store", "§eBoutique des Grades");
        fr.put("hotbar.store.lore", "§7Clic droit pour voir les Grades");
        fr.put("hotbar.prefs", "§bPréférences");
        fr.put("hotbar.prefs.lore", "§7Clic droit pour changer vos options");
        fr.put("menu.profile.title", "§8Mon Profil & Hub Social");
        fr.put("profile.quests", "§dArbre des Quêtes");
        fr.put("profile.achievements", "§6Succès & Paliers");
        fr.put("profile.collectibles", "§5Objets & Apparence");
        fr.put("profile.store", "§aBoutique des Grades");
        fr.put("profile.socials", "§bRéseaux Sociaux");
        fr.put("profile.standing", "§eStatut du Compte");
        fr.put("profile.language", "§3Langue : Français");
        fr.put("profile.friends", "§aListe d'Amis");
        fr.put("profile.party", "§dGroupe (Party)");
        fr.put("profile.guild", "§6Guilde / Clan");
        fr.put("msg.language_set", "§aLangue définie sur §e{lang}§a !");
        DICT.put("fr", fr);

        Map<String, String> de = new LinkedHashMap<>();
        de.put("hotbar.collectibles", "§dSammlerstücke & Begleiter");
        de.put("hotbar.collectibles.lore", "§7Rechtsklick für Hüte, Outfits & Haustiere");
        de.put("hotbar.myprofile", "§bMein Profil");
        de.put("hotbar.myprofile.lore", "§7Rechtsklick für Quests, Freunde & Gilde");
        de.put("hotbar.selector", "§aServer-Auswahl");
        de.put("hotbar.selector.lore", "§7Rechtsklick um einen Server zu wählen");
        de.put("hotbar.store", "§eRang-Shop & Vorteile");
        de.put("hotbar.store.lore", "§7Rechtsklick für Ränge & Upgrades");
        de.put("hotbar.prefs", "§bEinstellungen");
        de.put("hotbar.prefs.lore", "§7Rechtsklick für Einstellungen");
        de.put("menu.profile.title", "§8Mein Profil & Soziales");
        de.put("profile.quests", "§dQuest-Bäume");
        de.put("profile.achievements", "§6Erfolge & Meilensteine");
        de.put("profile.collectibles", "§5Sammlerstücke & Aussehen");
        de.put("profile.store", "§aRang-Shop & Vorteile");
        de.put("profile.socials", "§bSoziale Netzwerke");
        de.put("profile.standing", "§eKontostatus & Strafen");
        de.put("profile.language", "§3Sprache: Deutsch");
        de.put("profile.friends", "§aFreundesliste");
        de.put("profile.party", "§dGruppe (Party)");
        de.put("profile.guild", "§6Gilde / Clan");
        de.put("msg.language_set", "§aSprache auf §e{lang}§a geändert!");
        DICT.put("de", de);

        Map<String, String> ja = new LinkedHashMap<>();
        ja.put("hotbar.collectibles", "§dコレクションとペット");
        ja.put("hotbar.collectibles.lore", "§7右クリックで帽子・衣装・ペットを開く");
        ja.put("hotbar.myprofile", "§bマイプロフィール");
        ja.put("hotbar.myprofile.lore", "§7右クリックでクエスト・フレンド・ギルド");
        ja.put("hotbar.selector", "§aサーバー選択");
        ja.put("hotbar.selector.lore", "§7右クリックでサーバーを選ぶ");
        ja.put("hotbar.store", "§eランクストア");
        ja.put("hotbar.store.lore", "§7右クリックでランクと特典を見る");
        ja.put("hotbar.prefs", "§b設定");
        ja.put("hotbar.prefs.lore", "§7右クリックで設定を開く");
        ja.put("menu.profile.title", "§8マイプロフィール");
        ja.put("profile.quests", "§dクエストツリー");
        ja.put("profile.achievements", "§6実績とマイルストーン");
        ja.put("profile.collectibles", "§5コレクションと外見");
        ja.put("profile.store", "§aランクストア");
        ja.put("profile.socials", "§bSNSリンク");
        ja.put("profile.standing", "§eアカウント状態と履歴");
        ja.put("profile.language", "§3言語: 日本語");
        ja.put("profile.friends", "§aフレンドリスト");
        ja.put("profile.party", "§dパーティー");
        ja.put("profile.guild", "§6ギルド / クラン");
        ja.put("msg.language_set", "§a言語を §e{lang} §aに変更しました！");
        DICT.put("ja", ja);

        Map<String, String> zh = new LinkedHashMap<>();
        zh.put("hotbar.collectibles", "§d收藏品与宠物");
        zh.put("hotbar.collectibles.lore", "§7右键打开帽子、套装、道具与宠物");
        zh.put("hotbar.myprofile", "§b我的资料");
        zh.put("hotbar.myprofile.lore", "§7右键查看任务、好友与公会");
        zh.put("hotbar.selector", "§a服务器选择");
        zh.put("hotbar.selector.lore", "§7右键选择服务器");
        zh.put("hotbar.store", "§e会员商店与特权");
        zh.put("hotbar.store.lore", "§7右键查看会员等级与特权");
        zh.put("hotbar.prefs", "§b个人偏好");
        zh.put("hotbar.prefs.lore", "§7右键修改个人设置");
        zh.put("menu.profile.title", "§8我的资料与社交中心");
        zh.put("profile.quests", "§d任务树与剧情");
        zh.put("profile.achievements", "§6成就与里程碑");
        zh.put("profile.collectibles", "§5收藏品与外观");
        zh.put("profile.store", "§a会员商店与特权");
        zh.put("profile.socials", "§b社交账号绑定");
        zh.put("profile.standing", "§e账号信誉与处罚记录");
        zh.put("profile.language", "§3语言: 中文");
        zh.put("profile.friends", "§a好友列表");
        zh.put("profile.party", "§d组队系统");
        zh.put("profile.guild", "§6公会 / 战队");
        zh.put("msg.language_set", "§a语言已切换为 §e{lang}§a！");
        DICT.put("zh", zh);
    }

    private LocaleManager() {}

    public static String normalize(String code) {
        if (code == null || code.isBlank()) return "en";
        String lower = code.trim().toLowerCase(Locale.ROOT);
        return DICT.containsKey(lower) ? lower : "en";
    }

    public static LanguageOption getOption(String code) {
        String norm = normalize(code);
        for (LanguageOption opt : LANGUAGES) {
            if (opt.code().equals(norm)) return opt;
        }
        return LANGUAGES.get(0);
    }

    public static String tr(String lang, String key) {
        Map<String, String> map = DICT.getOrDefault(normalize(lang), DICT.get("en"));
        String val = map.get(key);
        if (val != null) return val;
        return DICT.get("en").getOrDefault(key, key);
    }
}
