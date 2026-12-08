package io.hammerhall.streamforge.repository;

import io.hammerhall.streamforge.data.DataSet;
import io.hammerhall.streamforge.data.Tsv;
import io.hammerhall.streamforge.domain.world.City;
import io.hammerhall.streamforge.domain.world.Country;
import io.hammerhall.streamforge.domain.world.CountryLanguage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;
import lombok.Getter;

/**
 * Данные «Мир» — профиль {@code small} набора {@code wld-data-v1} из выпусков {@code hammerhall-data}: страны,
 * города и языки (что взято и как собрано — {@code SOURCE.md} выпуска). Профиль {@code small} — все страны и языки,
 * города от 100 тысяч жителей и все столицы (в полном наборе — 138 355 городов от тысячи жителей).
 *
 * <p>Читается один раз, целиком, при создании; архив профиля скачивается при первом запуске и дальше лежит на
 * диске (см. {@link DataSet}).
 * <ul>
 *     <li>{@code countries.tsv.gz}         — 244 страны</li>
 *     <li>{@code cities.tsv.gz}            — 5 891 город</li>
 *     <li>{@code country_languages.tsv.gz} — 1 607 строк «страна — язык»</li>
 * </ul>
 *
 * <p>Пустое поле в файле — «нет значения»: у полей-обёрток ({@code lifeExpectancy},
 * {@code gnpOld}, {@code capital}) это {@code null}, у чисел-примитивов ({@code surfaceArea},
 * {@code population}, {@code gnp}) — ноль, у строк — пустая строка. Полей {@code indepYear},
 * {@code governmentForm} и {@code headOfState} в наборе нет — у всех стран они {@code null}.
 *
 * <p>Внешние ключи — по коду и номеру ({@code city.countryCode}, {@code country.capital},
 * {@code countryLanguage.countryCode}): соединения — работа задачи, а не загрузчика. Города
 * и языки, кроме того, разложены по своим странам ({@code country.cities},
 * {@code country.languages}).
 */
@Getter
public class WorldRepository {

    /**
     * Набор: паспорт {@code /data/wld-data-v1-small.files}, папка на диске —
     * {@code ~/.hammerhall/data/wld-data-v1-small}.
     */
    public static final String DATA_VERSION = "wld-data-v1-small";

    static final List<String> COUNTRIES = List.of("code", "code2", "name", "local_name", "continent", "region",
            "surface_area", "population", "life_expectancy", "gnp", "gnp_old", "capital");
    static final List<String> CITIES = List.of("id", "name", "country_code", "district", "population");
    static final List<String> LANGUAGES = List.of("country_code", "language", "official", "percentage");

    private final Map<String, Country> countries;
    private final Map<Integer, City> cities;
    private final List<CountryLanguage> languages;
    private final Set<String> continents;

    public WorldRepository() {
        this(DataSet.of(DATA_VERSION));
    }

    public WorldRepository(DataSet data) {
        countries = loadCountries(data);
        cities = loadCitiesAndLink(data);
        languages = loadLanguagesAndLink(data);
        continents = extractContinents();
    }

    private static Map<String, Country> loadCountries(DataSet data) {
        Map<String, Country> result = new HashMap<>();
        forEachRow(data, "countries.tsv.gz", COUNTRIES, f -> {
            Country country = new Country();
            country.setCode(f[0]);
            country.setCode2(f[1]);
            country.setName(f[2]);
            country.setLocalName(f[3]);
            country.setContinent(f[4]);
            country.setRegion(f[5]);
            country.setSurfaceArea(f[6].isEmpty() ? 0.0 : Double.parseDouble(f[6]));
            country.setPopulation(f[7].isEmpty() ? 0 : Integer.parseInt(f[7]));
            country.setLifeExpectancy(f[8].isEmpty() ? null : Double.valueOf(f[8]));
            country.setGnp(f[9].isEmpty() ? 0.0 : Double.parseDouble(f[9]));
            country.setGnpOld(f[10].isEmpty() ? null : Double.valueOf(f[10]));
            country.setCapital(f[11].isEmpty() ? null : Integer.valueOf(f[11]));
            result.put(country.getCode(), country);
        });
        return result;
    }

    private Map<Integer, City> loadCitiesAndLink(DataSet data) {
        Map<Integer, City> result = new HashMap<>(1 << 18);
        forEachRow(data, "cities.tsv.gz", CITIES, f -> {
            City city = new City(Integer.parseInt(f[0]), f[1], f[2], f[3], Integer.parseInt(f[4]));
            result.put(city.getId(), city);
            country(city.getCountryCode(), "Город " + city.getId()).getCities().add(city);
        });
        return result;
    }

    private List<CountryLanguage> loadLanguagesAndLink(DataSet data) {
        List<CountryLanguage> result = new ArrayList<>();
        forEachRow(data, "country_languages.tsv.gz", LANGUAGES, f -> {
            CountryLanguage language = new CountryLanguage(f[0], f[1], official(f[2]), Double.parseDouble(f[3]));
            result.add(language);
            country(language.getCountryCode(), "Язык " + language.getLanguage()).getLanguages().add(language);
        });
        return result;
    }

    private Country country(String code, String who) {
        Country country = countries.get(code);
        if (country == null) {
            throw new IllegalStateException(who + " ссылается на неизвестную страну: " + code);
        }
        return country;
    }

    private Set<String> extractContinents() {
        Set<String> result = new HashSet<>();
        for (Country country : countries.values()) {
            result.add(country.getContinent());
        }
        return result;
    }

    /** {@code t}/{@code f} — как булевы значения выгружает Postgres. */
    static boolean official(String raw) {
        return switch (raw) {
            case "t", "true" -> true;
            case "f", "false" -> false;
            default -> throw new IllegalStateException("official не t/f: " + raw);
        };
    }

    private static void forEachRow(DataSet data, String file, List<String> columns, Consumer<String[]> consumer) {
        try (Stream<String[]> rows = Tsv.rows(data.file(file), columns)) {
            rows.forEach(consumer);
        }
    }
}
