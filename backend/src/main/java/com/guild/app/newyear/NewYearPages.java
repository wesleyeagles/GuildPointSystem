package com.guild.app.newyear;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Páginas públicas do evento de Ano Novo da Cerberus (https://cerberus-games.com/tree, HTML do servidor, sem login):
 * <ul>
 *   <li>{@code /tree/decoration?r=N}: nível (1..5) de Toys, Garland e Star da raça N, e num comentário do HTML os pontos
 *       atuais e quantos o próximo nível pede ("Очков сейчас: <b>115</b>", "Нужно для уровня 2: <b>22500</b>");</li>
 *   <li>{@code /tree/day?r=N} (top do dia anterior) e {@code /tree/top?r=N} (geral): tabela com 3 colunas
 *       (Toys | Garland | Star), cada uma com até 30 "<div class=name>1. nick</div><div class=points>23</div>".</li>
 * </ul>
 * Raças: 0 Bellato, 1 Cora, 2 Accretia. A página só vale se a aba e a raça pedidas estiverem marcadas "active":
 * uma página de erro, de login ou de outra raça nunca vira dado.
 */
public final class NewYearPages {
    private NewYearPages() {}

    public enum Kind {
        DECORATION("decoration"), DAY("day"), TOP("top");
        public final String path;
        Kind(String path) { this.path = path; }
    }

    /** type: 0 Toys, 1 Garland, 2 Star. points/needed: null quando a página não traz (o comentário pode sumir). */
    public record Decoration(int type, int level, Integer points, Integer needed) {}

    public record Entry(int rank, String name, int points) {}

    static final String[] TYPE_IMAGES = {"toys-art", "garland-art", "star-art"};
    private static final Pattern LEVEL = Pattern.compile("cny26-level[^>]*>\\D*(\\d)\\D+?(\\d)");
    private static final Pattern BOLD = Pattern.compile("<b>\\s*(\\d+)\\s*</b>");
    private static final Pattern PLAYER = Pattern.compile(
            "class=\"name\">\\s*(\\d+)\\.\\s*(.*?)\\s*</div>\\s*<div class=\"points\">\\s*(\\d+)\\s*<", Pattern.DOTALL);

    /** A aba ({@code kind}) e a raça pedidas estão marcadas na página. */
    static boolean isPage(String html, Kind kind, int race) {
        if (html == null) return false;
        return active(html, "href=\"/tree/" + kind.path + "\"") && active(html, "href=\"/tree/" + kind.path + "?r=" + race + "\"");
    }

    private static boolean active(String html, String href) {
        int at = html.indexOf(href);
        if (at < 0) return false;
        int close = html.indexOf("</a>", at);
        return close > 0 && html.substring(at, close).contains("class=\"active\"");
    }

    /** Os 3 enfeites, na ordem Toys, Garland, Star; vazio se a página não tem os 3. */
    public static List<Decoration> decorations(String html) {
        List<Decoration> out = new ArrayList<>();
        String[] items = html.split("class=\"cny26-item\"");
        for (int type = 0; type < TYPE_IMAGES.length; type++) {
            Decoration found = null;
            for (int i = 1; i < items.length && found == null; i++) {
                String item = items[i];
                if (!item.contains(TYPE_IMAGES[type])) continue;
                Matcher level = LEVEL.matcher(item);
                if (!level.find()) return List.of();
                int value = Integer.parseInt(level.group(1)), max = Integer.parseInt(level.group(2));
                if (max != 5 || value < 1 || value > 5) return List.of();
                Integer points = null, needed = null;
                int tip = item.indexOf("cny26-tip");
                if (tip >= 0) {
                    Matcher bold = BOLD.matcher(item.substring(tip));
                    if (bold.find()) points = Integer.parseInt(bold.group(1));
                    if (bold.find()) needed = Integer.parseInt(bold.group(1));
                }
                found = new Decoration(type, value, points, needed);
            }
            if (found == null) return List.of();
            out.add(found);
        }
        return out;
    }

    /** As 3 colunas do top (Toys, Garland, Star); vazio se a tabela não tem 3 colunas. Coluna vazia é lista vazia. */
    public static List<List<Entry>> board(String html) {
        int table = html.indexOf("dataList-table");
        if (table < 0) return List.of();
        int end = html.indexOf("</table>", table);
        String body = html.substring(table, end < 0 ? html.length() : end);
        String[] cells = body.split("<td class=\"dataList-cell\"");
        if (cells.length != 4) return List.of();
        List<List<Entry>> out = new ArrayList<>();
        for (int c = 1; c < cells.length; c++) {
            List<Entry> column = new ArrayList<>();
            Matcher m = PLAYER.matcher(cells[c]);
            while (m.find() && column.size() < 100) {
                String name = unescape(m.group(2)).strip();
                if (name.isEmpty() || name.length() > 32) continue;
                column.add(new Entry(Integer.parseInt(m.group(1)), name, Integer.parseInt(m.group(3))));
            }
            out.add(List.copyOf(column));
        }
        return out;
    }

    static String unescape(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#039;", "'")
                .replace("&#39;", "'").replace("&amp;", "&");
    }
}
