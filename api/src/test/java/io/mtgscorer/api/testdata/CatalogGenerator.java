package io.mtgscorer.api.testdata;

import io.mtgscorer.api.catalog.NameKey;
import io.mtgscorer.api.testdata.GeneratedCatalog.Card;
import io.mtgscorer.api.testdata.GeneratedCatalog.Face;
import io.mtgscorer.api.testdata.GeneratedCatalog.Image;
import io.mtgscorer.api.testdata.GeneratedCatalog.Printing;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * A catalog shaped like Scryfall's default cards: mostly normal cards, a few percent multi-face
 * ({@code //}) cards whose faces carry the cost and type line, tokens that share names, names
 * beyond ASCII, a heavy tail of reprints led by the basic lands, promo sets beside the sets they
 * promote, years-only release dates and non-English printings.
 */
public final class CatalogGenerator {
  private CatalogGenerator() {}

  static final List<String> BASICS =
      List.of("Plains", "Island", "Swamp", "Mountain", "Forest", "Wastes");
  private static final List<String> BASIC_COLORS = List.of("W", "U", "B", "R", "G", "");
  private static final String[] COLORS = {"W", "U", "B", "R", "G"};

  // Layouts by their share of the 2026-09-27 catalog; the rest are normal.
  private static final String[] LAYOUTS = {
    "art_series", "token", "transform", "front_card", "planar", "saga", "adventure", "split",
    "vanguard", "scheme", "modal_dfc", "emblem", "double_faced_token", "class", "mutate", "flip",
    "meld", "prototype", "leveler", "case"
  };
  private static final double[] LAYOUT_SHARES = {
    0.058, 0.024, 0.0102, 0.0075, 0.0054, 0.005, 0.0043, 0.0035, 0.0028, 0.0026, 0.0025, 0.0023,
    0.0021, 0.0009, 0.0009, 0.0007, 0.0005, 0.0005, 0.0007, 0.0004
  };
  // Two faces and a card-level cost and type line of null: the shown fallback reads the faces.
  private static final Set<String> DOUBLE_FACED =
      Set.of("transform", "modal_dfc", "double_faced_token", "art_series", "meld");
  // Two faces sharing one side of the card: the card states the joined cost and type line.
  private static final Set<String> SPLIT_FACED = Set.of("split", "adventure", "flip");

  private static final String[] FIRST = {
    "Ancient",
    "Bitter",
    "Blazing",
    "Crimson",
    "Dread",
    "Ebon",
    "Fervent",
    "Gilded",
    "Hollow",
    "Iron",
    "Jade",
    "Keen",
    "Lucid",
    "Molten",
    "Noble",
    "Obsidian",
    "Pale",
    "Quiet",
    "Restless",
    "Sunlit",
    "Thorned",
    "Umbral",
    "Verdant",
    "Wicked",
    "Young",
    "Zealous",
    "Æther",
    "Jötun",
    "Lim-Dûl's",
    "Séance",
    "Dryad's",
    "Kytheon’s",
    "Ratonhnhaké:ton's",
    "Márton's",
    "Œil-de",
    "Nañeli's"
  };
  private static final String[] SECOND = {
    "Archivist",
    "Bastion",
    "Cartographer",
    "Drake",
    "Envoy",
    "Familiar",
    "Gargoyle",
    "Harbinger",
    "Inquisitor",
    "Juggernaut",
    "Keeper",
    "Lancer",
    "Mystic",
    "Nomad",
    "Oracle",
    "Paladin",
    "Quester",
    "Revenant",
    "Sentinel",
    "Tactician",
    "Usurper",
    "Vanguard",
    "Warden",
    "Wyrm",
    "Zealot",
    "Charm",
    "Rebuke",
    "Bargain",
    "Ritual",
    "Ascension",
    "Gambit",
    "Reckoning",
    "Bloom"
  };
  private static final String[] PLACES = {
    "the Vault", "Kaldheim", "Ravnica", "the Wastes", "Theros", "Dominaria", "Zendikar",
        "Innistrad",
    "Kamigawa", "Lorwyn", "Ixalan", "Tarkir", "the Multiverse", "Amonkhet", "Eldraine", "Fiora"
  };
  private static final String[] TOKENS = {
    "Soldier",
    "Zombie",
    "Treasure",
    "Spirit",
    "Goblin",
    "Clue",
    "Food",
    "Elf Warrior",
    "Beast",
    "Construct",
    "Saproling",
    "Thopter"
  };
  private static final String[] SUBTYPES = {
    "Human Wizard", "Elf Druid", "Goblin Warrior", "Zombie", "Angel", "Dragon", "Merfolk Rogue",
    "Vampire Noble", "Spirit", "Beast", "Golem", "Faerie Rogue", "Dwarf Berserker", "Elemental"
  };
  private static final String[] ARTISTS = {
    "Christopher Moeller",
    "Rebecca Guay",
    "Kev Walker",
    "Seb McKinnon",
    "Magali Villeneuve",
    "Néstor Ossandón Leal",
    "Jesper Ejsing",
    "Johannes Voss",
    "Zoltan Boros & Gabor Szikszai",
    "Kozato",
    "Wylie Beckert",
    "Volkan Baǵa"
  };
  private static final String[] LANGUAGES = {"es", "ja", "fr", "it", "de", "pt", "ko"};

  /** A set's identity. {@code promo} sets are named "p" + the set they promote. */
  record SetInfo(String code, String name, LocalDate releasedOn, SetInfo promo) {}

  public static GeneratedCatalog generate(DatasetScale scale, long seed) {
    SplittableRandom random = Ids.random(seed, "catalog");
    List<SetInfo> sets = sets(scale.sets(), Ids.random(seed, "sets"));
    List<Card> cards = new ArrayList<>(scale.cards());
    Set<String> names = new HashSet<>();
    long printingIndex = 0;
    for (int index = 0; index < scale.cards(); index++) {
      Draft draft = index < BASICS.size() * 2 ? basic(index) : draft(random, names, index);
      int printings = printings(random, index, scale);
      List<Printing> list = new ArrayList<>(printings);
      for (int p = 0; p < printings; p++)
        list.add(printing(random, sets, draft, Ids.uuid(seed, "printing", printingIndex++)));
      cards.add(
          new Card(
              index,
              Ids.uuid(seed, "oracle", index),
              draft.name,
              NameKey.normalize(draft.name),
              draft.layout,
              draft.manaCost,
              draft.manaValue,
              draft.oracleText,
              draft.typeLine,
              draft.colors,
              draft.identity,
              draft.faces,
              List.copyOf(list),
              draft.basic,
              draft.typeLine != null && draft.typeLine.startsWith("Legendary Creature")));
    }
    return new GeneratedCatalog(
        "catalog-" + Ids.sha256("generated-catalog/" + scale.name() + "/" + seed),
        seed,
        List.copyOf(cards));
  }

  /** A card's attributes before its printings are drawn. */
  private static final class Draft {
    String name;
    String layout = "normal";
    String manaCost;
    Double manaValue;
    String oracleText;
    String typeLine;
    List<String> colors;
    List<String> identity;
    List<Face> faces = List.of();
    boolean basic;
  }

  /** The first twelve cards: the basic lands and their snow-covered versions. */
  private static Draft basic(int index) {
    Draft draft = new Draft();
    boolean snow = index >= BASICS.size();
    String land = BASICS.get(index % BASICS.size());
    String color = BASIC_COLORS.get(index % BASICS.size());
    draft.name = (snow ? "Snow-Covered " : "") + land;
    draft.manaCost = "";
    draft.manaValue = 0.0;
    draft.typeLine =
        (land.equals("Wastes")
            ? "Basic Land"
            : "Basic " + (snow ? "Snow " : "") + "Land — " + land);
    draft.oracleText = color.isEmpty() ? "{T}: Add {C}." : "({T}: Add {" + color + "}.)";
    draft.colors = List.of();
    draft.identity = color.isEmpty() ? List.of() : List.of(color);
    draft.basic = true;
    return draft;
  }

  private static Draft draft(SplittableRandom random, Set<String> names, int index) {
    Draft draft = new Draft();
    draft.layout = layout(random);
    List<String> colors = colors(random);
    if (draft.layout.equals("token") || draft.layout.equals("double_faced_token")) {
      // Tokens share their names with other tokens; ties break on the oracle id.
      draft.name = TOKENS[random.nextInt(TOKENS.length)];
      String type = "Token Creature — " + draft.name;
      if (draft.layout.equals("double_faced_token")) {
        String back = TOKENS[random.nextInt(TOKENS.length)];
        draft.faces =
            List.of(
                new Face(0, draft.name, null, null, type, colors),
                new Face(1, back, null, null, "Token Creature — " + back, colors));
        draft.name = draft.name + " // " + back;
      } else {
        draft.typeLine = type;
        draft.manaCost = "";
      }
      draft.colors = colors;
      draft.identity = colors;
      return draft;
    }
    String front = uniqueName(random, names, index);
    String type = typeLine(random, colors.isEmpty());
    String cost = cost(random, colors, type);
    String text = text(random, front, type);
    draft.colors = colors;
    draft.identity = identity(random, colors);
    if (DOUBLE_FACED.contains(draft.layout) || SPLIT_FACED.contains(draft.layout)) {
      String back = draft.layout.equals("art_series") ? front : uniqueName(random, names, index);
      String backType =
          draft.layout.equals("adventure")
              ? (random.nextBoolean() ? "Instant" : "Sorcery") + " — Adventure"
              : draft.layout.equals("art_series") ? "Card" : typeLine(random, colors.isEmpty());
      String backCost = draft.layout.equals("transform") ? null : cost(random, colors, backType);
      if (draft.layout.equals("art_series")) {
        type = "Card";
        cost = null;
        text = null;
        draft.colors = null;
        draft.identity = null;
      }
      draft.faces =
          List.of(
              new Face(0, front, cost, text, type, draft.colors),
              new Face(1, back, backCost, text(random, back, backType), backType, draft.colors));
      draft.name = front + " // " + back;
      if (SPLIT_FACED.contains(draft.layout)) {
        draft.manaCost = cost + " // " + backCost;
        draft.typeLine = type + " // " + backType;
        draft.oracleText = null;
      }
      // Double-faced cards leave the card-level cost and type line to their faces.
      draft.manaValue = manaValue(cost);
      return draft;
    }
    draft.name = front;
    draft.manaCost = cost;
    draft.manaValue = manaValue(cost);
    draft.oracleText = text;
    draft.typeLine = type;
    return draft;
  }

  private static String layout(SplittableRandom random) {
    double roll = random.nextDouble();
    for (int i = 0; i < LAYOUTS.length; i++) {
      if (roll < LAYOUT_SHARES[i]) return LAYOUTS[i];
      roll -= LAYOUT_SHARES[i];
    }
    return "normal";
  }

  private static String uniqueName(SplittableRandom random, Set<String> names, int index) {
    for (int attempt = 0; ; attempt++) {
      String name =
          switch (random.nextInt(4)) {
            case 0 ->
                FIRST[random.nextInt(FIRST.length)] + " " + SECOND[random.nextInt(SECOND.length)];
            case 1 ->
                SECOND[random.nextInt(SECOND.length)]
                    + " of "
                    + PLACES[random.nextInt(PLACES.length)];
            case 2 ->
                FIRST[random.nextInt(FIRST.length)]
                    + ", "
                    + SECOND[random.nextInt(SECOND.length)]
                    + " of "
                    + PLACES[random.nextInt(PLACES.length)];
            default ->
                FIRST[random.nextInt(FIRST.length)]
                    + " "
                    + FIRST[random.nextInt(FIRST.length)].replace("'s", "")
                    + " "
                    + SECOND[random.nextInt(SECOND.length)];
          };
      if (attempt > 3) name = name + " " + roman(index % 3999 + 1);
      if (names.add(NameKey.normalize(name))) return name;
    }
  }

  private static String roman(int number) {
    int[] values = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
    String[] symbols = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};
    StringBuilder result = new StringBuilder();
    for (int i = 0; i < values.length; i++)
      while (number >= values[i]) {
        result.append(symbols[i]);
        number -= values[i];
      }
    return result.toString();
  }

  private static List<String> colors(SplittableRandom random) {
    double roll = random.nextDouble();
    int count = roll < 0.12 ? 0 : roll < 0.67 ? 1 : roll < 0.92 ? 2 : roll < 0.98 ? 3 : 5;
    List<String> chosen = new ArrayList<>();
    int start = random.nextInt(5);
    for (int i = 0; i < count; i++) chosen.add(COLORS[(start + i * (1 + random.nextInt(2))) % 5]);
    return wubrg(chosen);
  }

  private static List<String> identity(SplittableRandom random, List<String> colors) {
    if (random.nextDouble() >= 0.05) return colors;
    List<String> wider = new ArrayList<>(colors);
    wider.add(COLORS[random.nextInt(5)]);
    return wubrg(wider);
  }

  private static List<String> wubrg(List<String> colors) {
    List<String> ordered = new ArrayList<>();
    for (String color : COLORS) if (colors.contains(color)) ordered.add(color);
    return List.copyOf(ordered);
  }

  private static String typeLine(SplittableRandom random, boolean colorless) {
    double roll = random.nextDouble();
    String subtype = SUBTYPES[random.nextInt(SUBTYPES.length)];
    String legendary = random.nextDouble() < 0.15 ? "Legendary " : "";
    if (roll < 0.44) return legendary + "Creature — " + subtype;
    if (roll < 0.54) return "Instant";
    if (roll < 0.64) return "Sorcery";
    if (roll < 0.70) return legendary + "Enchantment" + (random.nextBoolean() ? " — Aura" : "");
    if (roll < 0.76) return legendary + "Artifact" + (random.nextBoolean() ? " — Equipment" : "");
    if (roll < 0.80) return "Artifact Creature — " + (colorless ? "Golem" : subtype);
    if (roll < 0.82) return "Enchantment Creature — " + subtype;
    if (roll < 0.89) return legendary + "Land" + (random.nextBoolean() ? " — Desert" : "");
    if (roll < 0.91) return "Legendary Planeswalker — " + subtype.split(" ")[0];
    if (roll < 0.92) return "Kindred Instant — " + subtype.split(" ")[0];
    if (roll < 0.93) return "Battle — Siege";
    return "Legendary Creature — " + subtype;
  }

  private static String cost(SplittableRandom random, List<String> colors, String type) {
    if (type.contains("Land")) return "";
    StringBuilder cost = new StringBuilder();
    int generic = random.nextInt(5);
    if (generic > 0 || colors.isEmpty()) cost.append('{').append(generic).append('}');
    for (String color : colors) {
      cost.append('{').append(color).append('}');
      if (random.nextDouble() < 0.3) cost.append('{').append(color).append('}');
    }
    return cost.toString();
  }

  private static Double manaValue(String cost) {
    if (cost == null) return null;
    double value = 0;
    for (String symbol : cost.replace("}", "").split("\\{")) {
      if (symbol.isEmpty()) continue;
      value += Character.isDigit(symbol.charAt(0)) ? Integer.parseInt(symbol) : 1;
    }
    return value;
  }

  private static String text(SplittableRandom random, String name, String type) {
    List<String> lines = new ArrayList<>();
    if (type.contains("Creature") && random.nextBoolean())
      lines.add(random.nextBoolean() ? "Flying" : "Trample, haste");
    switch (random.nextInt(6)) {
      case 0 -> lines.add("When " + name + " enters, draw a card.");
      case 1 -> lines.add("{T}: Add one mana of any color.");
      case 2 -> lines.add("Counter target spell unless its controller pays {3}.");
      case 3 -> lines.add(name + " deals 3 damage to any target.");
      case 4 ->
          lines.add(
              "Whenever a creature you control dies, create a 1/1 black Zombie creature token.");
      default -> lines.add("Search your library for a basic land card, reveal it, then shuffle.");
    }
    if (random.nextDouble() < 0.1) lines.add("“Every ending is a door.” —Ancient saying");
    return String.join("\n", lines);
  }

  /** Reprints: 954 for the most printed basic land in production, about three on average. */
  private static int printings(SplittableRandom random, int index, DatasetScale scale) {
    if (index < BASICS.size())
      return Math.max(1, scale.maxPrintings() - index * scale.maxPrintings() / 12);
    if (index < BASICS.size() * 2) return 1 + random.nextInt(8);
    int count =
        random.nextDouble() < 0.7
            ? 1 + (int) (-Math.log(1 - random.nextDouble()) * 1.2)
            : (int) Math.floor(1 / Math.pow(1 - random.nextDouble(), 1 / 1.5));
    return Math.min(count, Math.max(1, scale.maxPrintings() / 3));
  }

  private static List<SetInfo> sets(int count, SplittableRandom random) {
    int base = Math.max(1, (int) Math.round(count / 1.2));
    List<SetInfo> sets = new ArrayList<>();
    Set<String> codes = new HashSet<>();
    Set<String> names = new HashSet<>();
    for (int i = 0; i < base; i++) {
      String code;
      do code = setCode(random);
      while (!codes.add(code) || codes.contains("p" + code));
      LocalDate released = LocalDate.of(1993, 8, 5).plusDays(random.nextInt(12_100));
      if (random.nextDouble() < 0.05) released = released.withDayOfYear(1);
      String name;
      do name = setName(random);
      while (!names.add(name));
      SetInfo promo = null;
      // The first sets get a promo set each, up to the requested total.
      if (i < count - base) {
        promo = new SetInfo("p" + code, name + " Promos", released.minusDays(7), null);
        codes.add(promo.code());
      }
      sets.add(new SetInfo(code, name, random.nextDouble() < 0.01 ? null : released, promo));
    }
    return List.copyOf(sets);
  }

  private static String setCode(SplittableRandom random) {
    String alphabet = "abcdefghijklmnoqrstuvwxyz0123456789";
    StringBuilder code = new StringBuilder();
    code.append(alphabet.charAt(random.nextInt(25)));
    for (int i = 0; i < 2; i++) code.append(alphabet.charAt(random.nextInt(alphabet.length())));
    return code.toString();
  }

  private static String setName(SplittableRandom random) {
    String place = PLACES[random.nextInt(PLACES.length)];
    return switch (random.nextInt(4)) {
      case 0 -> "Return to " + place;
      case 1 -> SECOND[random.nextInt(SECOND.length)] + "s of " + place;
      case 2 -> place.replace("the ", "") + ": " + FIRST[random.nextInt(FIRST.length)] + " Dawn";
      default -> "Commander " + place.replace("the ", "") + " " + (2000 + random.nextInt(27));
    };
  }

  private static Printing printing(
      SplittableRandom random, List<SetInfo> sets, Draft draft, java.util.UUID id) {
    SetInfo set = sets.get(random.nextInt(sets.size()));
    if (set.promo() != null && random.nextDouble() < 0.2) set = set.promo();
    String number = Integer.toString(1 + random.nextInt(320));
    double variant = random.nextDouble();
    if (variant < 0.03) number = number + "a";
    else if (variant < 0.05) number = "★" + number;
    else if (variant < 0.06) number = "T" + number;
    double rarityRoll = random.nextDouble();
    String rarity =
        draft.basic
            ? "common"
            : rarityRoll < 0.359
                ? "rare"
                : rarityRoll < 0.679
                    ? "common"
                    : rarityRoll < 0.908
                        ? "uncommon"
                        : rarityRoll < 0.997 ? "mythic" : rarityRoll < 0.9999 ? "special" : "bonus";
    String language =
        random.nextDouble() < 0.978 ? "en" : LANGUAGES[random.nextInt(LANGUAGES.length)];
    double gamesRoll = random.nextDouble();
    List<String> games =
        gamesRoll < 0.388
            ? List.of("mtgo", "paper")
            : gamesRoll < 0.771
                ? List.of("paper")
                : gamesRoll < 0.913
                    ? List.of("arena", "mtgo", "paper")
                    : gamesRoll < 0.96
                        ? List.of("mtgo")
                        : gamesRoll < 0.989
                            ? List.of("arena")
                            : gamesRoll < 0.9985
                                ? List.of("arena", "paper")
                                : gamesRoll < 0.9995 ? List.of("arena", "mtgo") : List.of("astral");
    String artist = random.nextDouble() < 0.02 ? null : ARTISTS[random.nextInt(ARTISTS.length)];
    String uri =
        "https://cards.scryfall.io/large/front/" + id.toString().charAt(0) + "/" + id + ".jpg";
    List<Image> images =
        DOUBLE_FACED.contains(draft.layout)
            ? List.of(
                new Image(0, uri, artist), new Image(1, uri.replace("/front/", "/back/"), artist))
            : List.of(new Image(-1, uri, artist));
    return new Printing(
        id, set.code(), set.name(), number, rarity, set.releasedOn(), language, games, images);
  }
}
