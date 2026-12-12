package dev.minihub.questshud;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Trade catalog and world reference inside the Night Guide shell. */
final class NightWorldGuide {
    enum Tab {
        ITEMS("Предметы"), TRADES("Торговля"), STRUCTURES("Структуры"), BIOMES("Биомы");
        final String label;
        Tab(String label) { this.label = label; }
    }

    private static final int TOP = NightKit.BODY_Y + 2, BOTTOM = NightKit.BOTTOM - 2, VIEW = BOTTOM - TOP;
    private static final int LEFT = NightKit.CX, WIDTH = NightKit.CR - LEFT;
    private static final int RIGHT = NightKit.DX, LIST_WIDTH = NightKit.DR - RIGHT;
    private final NightKit.Scroll body = new NightKit.Scroll(), list = new NightKit.Scroll();
    private final java.util.EnumMap<Tab, String> selections = new java.util.EnumMap<>(Tab.class);
    final NightSearch search = new NightSearch(() -> list.offset = 0);
    private final BiConsumer<Tab, String> go;
    private final Consumer<String> item;
    private enum Region {
        ALL("Все"), OVERWORLD("Верхний мир"), CAVES("Пещеры"), NETHER("Незер"), END("Край");
        final String label;
        Region(String label) { this.label = label; }
    }

    private final java.util.EnumMap<Tab, Region> regions = new java.util.EnumMap<>(Tab.class);
    private String detail = "";
    private int bodyHeight, listHeight;

    NightWorldGuide(BiConsumer<Tab, String> go, Consumer<String> item) {
        this.go = go;
        this.item = item;
    }

    String selected(Tab tab) { return selections.get(tab); }

    void select(Tab tab, String id) {
        search.reset();
        search.placeholder(switch (tab) {
            case TRADES -> "Поиск жителя";
            case STRUCTURES -> "Поиск постройки";
            case BIOMES -> "Поиск биома";
            default -> "Поиск · Ctrl+F";
        });
        if (id != null) regions.remove(tab);
        list.offset = 0;
        update(tab, id == null ? selections.get(tab) : id);
    }

    private void update(Tab tab, String id) {
        if (id == null) selections.remove(tab);
        else selections.put(tab, id);
        detail = "";
        body.offset = 0;
    }

    private record Row(String id, String label, String note, String icon) {}

    private List<Row> rows(Tab tab) {
        var data = NightWorldData.data();
        var out = new ArrayList<Row>();
        switch (tab) {
            case TRADES -> {
                data.index().trades().forEach((id, pools) -> out.add(new Row(id, NightWorldData.merchantName(id),
                    "Сделок · " + pools.stream().mapToInt(pool -> pool.trades().size()).sum(),
                    id.equals("wandering_trader") ? "lead" : NightWorldData.station(id))));
                for (String id : List.of("none", "nitwit")) out.add(new Row(id, NightWorldData.merchantName(id), "Без сделок", ""));
            }
            case STRUCTURES -> data.structures().forEach(s -> out.add(new Row(s.id(), s.name(),
                s.containers().isEmpty() ? "Где искать" : "Источников · " + s.containers().size(), structureIcon(s.id()))));
            case BIOMES -> data.biomes().forEach(b -> out.add(new Row(b.id(), b.name(), b.region(), biomeIcon(b.region()))));
            default -> { }
        }
        var order = Collator.getInstance(Locale.forLanguageTag("ru"));
        out.sort(Comparator.comparing(Row::label, order));
        return out;
    }

    private static String structureIcon(String id) {
        return switch (id) {
            case "bastion", "portal" -> "obsidian";
            case "fortress" -> "nether_bricks";
            case "dungeon" -> "spawner";
            case "trial" -> "trial_key";
            case "end_city" -> "purpur_block";
            case "ancient_city" -> "sculk";
            case "igloo" -> "snow_block";
            case "desert_pyramid", "desert_well" -> "sandstone";
            case "monument", "ocean_ruins" -> "prismarine";
            case "trail_ruins" -> "brush";
            case "camp" -> "campfire";
            default -> "chest";
        };
    }

    private static String biomeIcon(String region) {
        if (region.startsWith("Незер")) return "netherrack";
        if (region.equals("Край")) return "end_stone";
        if (region.endsWith("океан") || region.endsWith("вода")) return "water_bucket";
        if (region.endsWith("пещеры")) return "deepslate";
        if (region.endsWith("снег")) return "snow_block";
        if (region.endsWith("сухие")) return "sand";
        return "grass_block";
    }

    private boolean inRegion(Tab tab, Row row) {
        var region = regions.getOrDefault(tab, Region.ALL);
        if (region == Region.ALL) return true;
        if (tab == Tab.BIOMES) return region == Region.CAVES ? row.note().endsWith("пещеры") : row.note().startsWith(region.label);
        return switch (region) {
            case NETHER -> List.of("fortress", "bastion", "nether_fossil", "portal").contains(row.id());
            case END -> row.id().equals("end_city");
            case CAVES -> List.of("ancient_city", "trial", "stronghold", "dungeon", "mineshaft").contains(row.id());
            default -> !List.of("fortress", "bastion", "nether_fossil", "end_city").contains(row.id());
        };
    }

    void filters(GuiGraphicsExtractor g, NightSections.Host host, NightKit.Hits hits, Tab tab, int mx, int my) {
        if (tab != Tab.STRUCTURES && tab != Tab.BIOMES) return;
        Font f = host.font();
        int x = LEFT;
        for (var region : Region.values()) {
            String label = tab == Tab.STRUCTURES && region == Region.CAVES ? "Подземные" : region.label;
            int w = NightKit.chipWidth(f, label);
            boolean hover = NightAfterPages.over(mx, my, x, 59, w, 13);
            NightKit.chip(g, f, x, 59, label, regions.getOrDefault(tab, Region.ALL) == region, hover);
            hits.add(x, 59, w, 13, () -> {
                regions.put(tab, region);
                list.offset = 0;
                body.offset = 0;
            });
            x += w + 4;
        }
    }

    private boolean matches(Tab tab, Row row) {
        if (search.matches(row.label() + " " + row.note() + " " + row.id())) return true;
        if (tab == Tab.TRADES && row.id().equals("wandering_trader") && search.matches("бродячий торговец")) return true;
        if (tab == Tab.STRUCTURES) {
            if (row.id().equals("dungeon") && search.matches("данж подземелье рассадник dungeon")) return true;
            return NightWorldData.data().structures().stream().filter(s -> s.id().equals(row.id()))
                .anyMatch(s -> search.matches(String.join(" ", s.variants()) + " " + s.location()));
        }
        return false;
    }

    void draw(GuiGraphicsExtractor g, NightSections.Host host, NightKit.Hits hits, Tab tab, int mx, int my) {
        Font f = host.font();
        var rows = rows(tab).stream().filter(row -> inRegion(tab, row) && matches(tab, row)).toList();
        String id = selections.get(tab);
        Row selected = rows.stream().filter(row -> row.id().equals(id)).findFirst().orElse(null);
        if (selected == null && !rows.isEmpty()) {
            selected = rows.getFirst();
            update(tab, selected.id());
        }
        NightKit.split(g);
        g.enableScissor(RIGHT - 2, TOP, NightKit.DR + 5, BOTTOM);
        int y = TOP + 5 - list.offset;
        NightShell.heading(g, f, tab.label + " · " + rows.size(), RIGHT, y, NightShell.MUTED);
        y += 14;
        for (Row row : rows) {
            if (y + 27 > TOP && y < BOTTOM) {
                int start = Math.max(y, TOP), h = Math.min(BOTTOM, y + 27) - start;
                boolean hover = NightAfterPages.over(mx, my, RIGHT, start, LIST_WIDTH, h);
                NightKit.tile(g, RIGHT, y, LIST_WIDTH, 27, row.equals(selected), hover, false);
                if (!row.icon().isEmpty()) NightKit.item(g, "minecraft:" + row.icon(), RIGHT + 5, y + 5, 16);
                NightKit.cut(g, f, row.label(), RIGHT + 25, y + 5, LIST_WIDTH - 29, NightShell.INK);
                NightKit.small(g, f, row.note(), RIGHT + 25, y + 15, LIST_WIDTH - 29, NightShell.MUTED);
                if (hover) {
                    host.tooltip(row.label());
                    g.requestCursor(CursorTypes.POINTING_HAND);
                }
                hits.add(RIGHT, start, LIST_WIDTH, h, () -> update(tab, row.id()));
            }
            y += 30;
        }
        g.disableScissor();
        listHeight = y - TOP + list.offset;
        list.clamp(listHeight, VIEW);
        NightAfterPages.scrollBar(g, NightKit.DR + 4, TOP, VIEW, listHeight, VIEW, list.offset);
        if (selected == null) {
            NightKit.empty(g, f, "Ничего не найдено. Проверь запрос или выбери «Все».", LEFT, TOP, WIDTH, VIEW);
            bodyHeight = 0;
            return;
        }

        g.enableScissor(LEFT - 2, TOP, NightKit.CR + 4, BOTTOM);
        int start = TOP + 7 - body.offset;
        NightKit.title(g, f, selected.label(), LEFT, start, WIDTH, NightShell.INK);
        var pane = new Pane(g, f, host, hits, mx, my, start + 18);
        switch (tab) {
            case TRADES -> trade(pane, selected.id());
            case STRUCTURES -> structure(pane, selected.id());
            case BIOMES -> biome(pane, selected.id());
            default -> { }
        }
        g.disableScissor();
        bodyHeight = pane.y - start + 12;
        body.clamp(bodyHeight, VIEW);
        NightAfterPages.scrollBar(g, NightKit.CR + 4, TOP, VIEW, bodyHeight, VIEW, body.offset);
    }

    private final class Pane {
        final GuiGraphicsExtractor g;
        final Font f;
        final NightSections.Host host;
        final NightKit.Hits hits;
        final int mx, my;
        int y;

        Pane(GuiGraphicsExtractor g, Font f, NightSections.Host host, NightKit.Hits hits, int mx, int my, int y) {
            this.g = g;
            this.f = f;
            this.host = host;
            this.hits = hits;
            this.mx = mx;
            this.my = my;
            this.y = y;
        }

        void heading(String text) {
            NightShell.heading(g, f, text, LEFT, y, NightShell.GOLD);
            y += 14;
        }

        void paragraph(String text) {
            y = NightKit.wrap(g, f, text, LEFT, y, WIDTH, NightShell.INK, 0) + 8;
        }

        boolean visible(int height) { return y + height > TOP && y < BOTTOM; }

        void action(int x, int rowY, int w, int h, Runnable run) {
            int start = Math.max(rowY, TOP), height = Math.min(BOTTOM, rowY + h) - start;
            if (height <= 0) return;
            hits.add(x, start, w, height, run);
            if (NightAfterPages.over(mx, my, x, start, w, height)) g.requestCursor(CursorTypes.POINTING_HAND);
        }

        void link(String label, Runnable run) {
            if (visible(20)) {
                boolean hover = NightAfterPages.over(mx, my, LEFT, Math.max(TOP, y), WIDTH, Math.min(BOTTOM, y + 20) - Math.max(TOP, y));
                NightKit.well(g, LEFT, y, WIDTH, 20, hover);
                NightKit.cut(g, f, label, LEFT + 6, y + 6, WIDTH - 12, NightShell.INK);
                action(LEFT, y, WIDTH, 20, run);
            }
            y += 23;
        }

        void choice(String label, String key) {
            if (visible(20)) {
                boolean hover = NightAfterPages.over(mx, my, LEFT, Math.max(TOP, y), WIDTH, Math.min(BOTTOM, y + 20) - Math.max(TOP, y));
                boolean active = key.equals(detail);
                NightKit.well(g, LEFT, y, WIDTH, 20, hover || active);
                NightKit.cut(g, f, (active ? "▾  " : "›  ") + label, LEFT + 6, y + 6, WIDTH - 12, active ? NightShell.GOLD : NightShell.INK);
                action(LEFT, y, WIDTH, 20, () -> detail = active ? "" : key);
            }
            y += 23;
        }
    }

    private void trade(Pane p, String id) {
        String station = NightWorldData.station(id);
        if (id.equals("wandering_trader")) {
            p.paragraph("Ищи рядом с игроками на поверхности. Ассортимент случайный. Покупки и продажи в списке показаны отдельными группами.");
        } else if (id.equals("none") || id.equals("nitwit")) {
            p.paragraph(id.equals("none") ? "Безработный житель может взять профессию у свободного рабочего блока. Сделок пока нет."
                : "Житель в зелёной одежде не берёт профессию и не торгует.");
            return;
        } else if (!station.isEmpty()) {
            String block = "minecraft:" + station;
            p.link("Рабочий блок · " + NightRecipes.name(block), () -> item.accept(block));
            p.paragraph("Доступные сделки выбираются из списка уровня. Цены показаны до скидок, спроса и доплаты за чары.");
        }
        var pools = NightWorldData.data().index().trades().getOrDefault(id, List.of());
        if (!pools.isEmpty()) poolChoices(p, pools);
        NightShell.heading(p.g, p.f, "Отдаёшь", LEFT + 6, p.y, NightShell.MUTED);
        NightShell.heading(p.g, p.f, "Получаешь", LEFT + 169, p.y, NightShell.MUTED);
        p.y += 14;
        for (var pool : pools) {
            if (!detail.isEmpty() && !detail.equals(pool.level())) continue;
            p.heading(NightWorldData.poolName(pool.level()) + " · " + pool.trades().size() + " вариантов");
            for (var deal : pool.trades()) drawTrade(p, deal);
            p.y += 6;
        }
    }

    private void poolChoices(Pane p, List<NightWorldData.Pool> pools) {
        var labels = new ArrayList<String>();
        labels.add("Все");
        for (var pool : pools) labels.add(switch (pool.level()) {
            case "buying" -> "Покупает";
            case "common" -> "Обычные";
            case "uncommon" -> "Редкие";
            default -> pool.level().substring("level_".length());
        });
        int x = LEFT;
        if (p.y >= TOP && p.y + 20 <= BOTTOM) for (int i = 0; i < labels.size(); i++) {
            String label = labels.get(i);
            String key = i == 0 ? "" : pools.get(i - 1).level();
            int w = Math.max(34, p.f.width(label) + 15);
            NightAfterPages.button(p.g, p.f, p.hits, x, p.y, w, 18, label,
                key.equals(detail) ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN, true, p.mx, p.my, () -> {
                    detail = key;
                    body.offset = 0;
                });
            x += w + 4;
        }
        p.y += 25;
    }

    private void drawTrade(Pane p, NightWorldData.Trade t) {
        String effects = notes(t.flags());
        if (!t.regions().isEmpty()) {
            String region = "Тип жителя · " + String.join(", ", t.regions().stream().map(NightWorldData::variantName).toList());
            effects = effects.isEmpty() ? region : effects + " · " + region;
        }

        if (t.doublePrice()) effects += (effects.isEmpty() ? "" : " · ") + "некоторые чары стоят вдвое дороже";
        int h = Math.max(25, t.takes().size() * 18 + 5);
        if (p.visible(h)) {
            NightKit.well(p.g, LEFT, p.y, WIDTH, h, false);
            int i = 0;
            for (var in : t.takes()) {
                String amount = in.amount() == 0 ? "" : in.amount() + " × ";
                String label = amount + in.name() + (t.variable() && i == 0 ? " + цена чар" : "");
                stackLine(p, in.id(), label, LEFT + 4, p.y + 3 + i * 18, 147);
                i++;
            }
            p.g.text(p.f, "→", LEFT + 153, p.y + 7, NightShell.GOLD, false);
            var give = t.gives();
            String name = t.effect().isEmpty() ? give.name() : NightRecipes.name(give.id() + "@" + t.effect());
            String limit = t.uses() > 0 ? " · лимит обменов " + t.uses() : "";
            stackLine(p, give.id(), give.amount() + " × " + name, LEFT + 169, p.y + 3, WIDTH - 173, limit);
        }
        p.y += h + 2;
        if (!effects.isBlank()) {
            p.y = NightKit.wrap(p.g, p.f, effects, LEFT + 5, p.y, WIDTH - 10, NightShell.MUTED, 0) + 3;
        }
        p.y += 4;
    }

    private void stackLine(Pane p, String id, String label, int x, int y, int w) {
        stackLine(p, id, label, x, y, w, "");
    }

    private void stackLine(Pane p, String id, String label, int x, int y, int w, String info) {
        boolean hover = p.my >= TOP && p.my < BOTTOM && NightAfterPages.over(p.mx, p.my, x, y, w, 17);
        if (hover) p.g.fill(x, y, x + w, y + 17, NightShell.HOVER);
        NightKit.item(p.g, id, x, y, 16);
        NightKit.cut(p.g, p.f, label, x + 19, y + 4, w - 20, NightShell.INK);
        if (hover) p.host.tooltip(label + info);
        p.action(x, y, w, 17, () -> item.accept(id));
    }

    private void structure(Pane p, String id) {
        var data = NightWorldData.data();
        var s = data.structures().stream().filter(v -> v.id().equals(id)).findFirst().orElseThrow();
        p.heading("Где появляется");
        p.paragraph(s.location());
        p.heading("Как найти быстрее");
        p.paragraph(s.route());

        if (!s.containers().isEmpty()) {
            p.heading("Возможная добыча");
            p.paragraph("Нажми на источник. Количество в списке указано за одно выпадение.");
            for (var c : s.containers()) {
                var loot = data.index().loot().getOrDefault(c.id(), List.of());
                p.choice(c.label() + " · " + loot.size(), c.id());
                if (c.id().equals(detail)) for (var entry : loot) drawLoot(p, entry);
            }
        }
        switch (id) {
            case "igloo" -> fixed(p, "Кактус в горшке", "cactus", "Зельеварка", "brewing_stand", "Взрывное зелье слабости", "splash_potion");
            case "end_city" -> fixed(p, "Элитры в рамке на корабле", "elytra", "Два зелья лечения II на корабле", "potion");
            case "monument" -> fixed(p, "Мокрые губки · комнаты и древние стражи", "wet_sponge", "Золотые блоки · центральная камера", "gold_block");
            case "swamp_hut" -> fixed(p, "Котёл", "cauldron", "Верстак", "crafting_table", "Красный гриб в горшке", "red_mushroom");
            default -> { }
        }
        mobs(p, id);
        if (!s.biomes().isEmpty() && s.biomes().size() < 30) {
            p.heading("Подходящие биомы");
            for (String biome : s.biomes()) p.link(NightWorldData.biomeName(biome), () -> go.accept(Tab.BIOMES, biome));
        }
        if (!s.variants().isEmpty()) {
            p.heading("Если разрешены команды");
            for (String v : s.variants()) copy(p, "/locate structure minecraft:" + v);
        }
    }

    private void mobs(Pane p, String id) {
        List<String> mobs = switch (id) {
            case "dungeon" -> List.of("zombie", "skeleton", "spider");
            case "mineshaft" -> List.of("cave_spider");
            case "trial" -> List.of("breeze");
            case "fortress" -> List.of("blaze", "wither_skeleton");
            case "monument" -> List.of("guardian", "elder_guardian");
            case "mansion" -> List.of("evoker", "vindicator");
            case "end_city" -> List.of("shulker");
            case "swamp_hut" -> List.of("witch");
            case "pillager_outpost" -> List.of("pillager");
            case "ocean_ruins" -> List.of("drowned");
            default -> List.of();
        };
        if (mobs.isEmpty()) return;
        p.heading("Добыча с характерных мобов");
        p.paragraph("В таблицах мобов есть случайные и условные выпадения. Снаряжение в руках и на мобах учитывается отдельно игрой.");
        var tables = NightWorldData.data().index().loot();
        for (String mob : mobs) {
            String key = "entities/" + mob;
            var loot = tables.getOrDefault(key, List.of());
            String label = net.minecraft.network.chat.Component.translatable("entity.minecraft." + mob).getString();
            p.choice(label + " · " + loot.size(), key);
            if (key.equals(detail)) for (var entry : loot) drawLoot(p, entry);
        }
    }

    private void fixed(Pane p, String... pairs) {
        p.heading("Можно забрать на месте");
        for (int i = 0; i < pairs.length; i += 2) {
            String id = "minecraft:" + pairs[i + 1];
            p.link(pairs[i], () -> item.accept(id));
        }
    }

    private void drawLoot(Pane p, NightWorldData.Loot loot) {
        String variant = loot.notes().stream().filter(v -> v.startsWith("@")).findFirst().orElse("");
        String count = loot.min() == loot.max() ? "" + loot.min() : loot.min() + "–" + loot.max();
        if (p.visible(20)) stackLine(p, loot.id(), count + " × " + NightRecipes.name(loot.id() + variant), LEFT + 8, p.y, WIDTH - 12);
        p.y += 19;
        String note = notes(loot.notes());
        if (!note.isEmpty()) p.y = NightKit.wrap(p.g, p.f, note, LEFT + 27, p.y, WIDTH - 30, NightShell.MUTED, 0) + 3;
    }

    private static String notes(List<String> codes) {
        var labels = new java.util.LinkedHashSet<String>();
        for (String code : codes) {
            String label = switch (code) {
                case "enchant_randomly", "enchant_with_levels", "set_enchantments" -> "с чарами";
                case "conditional" -> "возможны условия выпадения";
                case "looting_count" -> "«Добыча» может увеличить количество";
                case "set_damage" -> "может быть повреждён";
                case "set_random_potion" -> "случайный эффект";
                case "set_stew_effect" -> "случайный эффект похлёбки";
                case "set_instrument" -> "один из вариантов звучания";
                case "exploration_map" -> "карта ведёт к структуре";
                default -> code.startsWith("bottle:") ? "вариант уровня дурного знамения" : "";
            };
            if (!label.isBlank()) labels.add(label);
        }
        return String.join(" · ", labels);
    }

    private void biome(Pane p, String id) {
        var data = NightWorldData.data();
        var b = data.biomes().stream().filter(v -> v.id().equals(id)).findFirst().orElseThrow();
        p.heading(b.region());
        p.paragraph(b.terrain());
        p.heading("Как найти быстрее");
        p.paragraph(b.route());
        if (b.region().startsWith("Верхний мир")) {
            p.heading("Как выбирается биом");
            String climate = b.region().endsWith("пещеры")
                ? "Подземный биом зависит от глубины и климата точки. Биом над пещерой может быть другим. Азалия и серный источник иногда дают ориентир прямо на поверхности."
                : "Генерация учитывает тепло, влажность, расстояние от океана, эрозию, форму рельефа и глубину. Поэтому соседние биомы часто похожи. Искать только по сторонам света смысла нет.";
            p.paragraph(climate + " Проверяй текущий биом на экране F3, если разрешена полная отладочная информация.");
        } else if (b.region().equals("Незер")) {
            p.paragraph("Биомы Незера распределяются по отдельной карте климатических параметров. Граница может проходить под открытой площадкой или над ней.");
        } else if (b.region().equals("Край")) {
            p.paragraph("На центральном острове свой биом. На внешних островах биом зависит от формы и высоты острова. Осматривай несколько соседних островов.");
        }
        var local = data.structures().stream().filter(s -> s.biomes().contains(id) && s.biomes().size() < 30).toList();
        if (!local.isEmpty()) {
            p.heading("Связанные структуры");
            for (var s : local) p.link(s.name(), () -> go.accept(Tab.STRUCTURES, s.id()));
        }
        p.heading("Если разрешены команды");
        copy(p, "/locate biome minecraft:" + id);
    }

    private void copy(Pane p, String command) {
        p.link(command, () -> {
            var client = net.minecraft.client.Minecraft.getInstance();
            client.keyboardHandler.setClipboard(command);
            p.host.toast("Команда скопирована");
        });
    }

    boolean scroll(double x, double y, double amount) {
        if (y < TOP) return false;
        return x >= NightKit.SPLIT ? list.wheel(amount, 30, listHeight, VIEW) : body.wheel(amount, 25, bodyHeight, VIEW);
    }
}
