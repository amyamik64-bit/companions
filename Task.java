package comp;

public enum Task {
    FOLLOW("За мной", "за мной", "ко мне", "следуй", "иди сюда"),
    STAY("Стой", "стой", "жди", "стоп"),
    GUARD("Защищай", "защи", "охраняй"),
    WOOD("Дерево", "дерев", "дрова", "руби"),
    MINE("Шахта", "шахт", "копай", "руду"),
    FOOD("Еда", "еду", "еда", "охот", "мяс"),
    FARM("Огород", "огород", "ферм", "сад", "урожай");

    public final String title;
    private final String[] words;

    Task(String title, String... words) {
        this.title = title;
        this.words = words;
    }

    public static Task parse(String text) {
        for (Task t : values())
            for (String w : t.words)
                if (text.contains(w)) return t;
        return null;
    }
}
