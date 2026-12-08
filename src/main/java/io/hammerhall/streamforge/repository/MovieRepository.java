package io.hammerhall.streamforge.repository;

import io.hammerhall.streamforge.data.DataSet;
import io.hammerhall.streamforge.data.Tsv;
import io.hammerhall.streamforge.domain.movie.Actor;
import io.hammerhall.streamforge.domain.movie.Director;
import io.hammerhall.streamforge.domain.movie.DirectorGenre;
import io.hammerhall.streamforge.domain.movie.Genre;
import io.hammerhall.streamforge.domain.movie.Movie;
import io.hammerhall.streamforge.domain.movie.Role;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import lombok.Getter;

/**
 * Данные «Кино» — профиль {@code small} набора {@code mov-data-v1} из выпусков {@code hammerhall-data}: фильмы,
 * жанры, режиссёры, актёры и роли (что взято и как собрано — {@code SOURCE.md} выпуска). Профиль {@code small} —
 * 1 % самых известных фильмов полного набора (в полном — 384 291) со всеми их режиссёрами, актёрами и ролями.
 *
 * <p>Читается один раз, целиком, при создании: восемь таблиц, 139 тысяч строк. Архив профиля скачивается при
 * первом запуске и дальше лежит на диске (см. {@link DataSet}).
 *
 * <ul>
 *     <li>{@code genres.tsv.gz}            — 24 жанра ({@code id}, {@code name})</li>
 *     <li>{@code movies.tsv.gz}            — 3 843 фильма</li>
 *     <li>{@code directors.tsv.gz}         — 1 794 режиссёра</li>
 *     <li>{@code actors.tsv.gz}            — 34 770 актёров</li>
 *     <li>{@code movies_directors.tsv.gz}  — связи фильм↔режиссёр</li>
 *     <li>{@code movies_genres.tsv.gz}     — связи фильм↔жанр</li>
 *     <li>{@code directors_genres.tsv.gz}  — доля жанра в работах режиссёра</li>
 *     <li>{@code roles.tsv.gz}             — 75 607 ролей</li>
 * </ul>
 *
 * <p>{@code Movie.genres} и {@code Movie.directors} связываются при загрузке. Актёры, роли и
 * жанры режиссёров — плоские коллекции по ключам: соединения — работа задачи, а не загрузчика.
 * Колонки, которых в модели нет ({@code title_ru}, {@code runtime}, {@code name_ru} и другие),
 * загрузчик пропускает.
 */
@Getter
public class MovieRepository {

	/**
	 * Набор: паспорт {@code /data/mov-data-v1-small.files}, папка на диске —
	 * {@code ~/.hammerhall/data/mov-data-v1-small}.
	 */
	public static final String DATA_VERSION = "mov-data-v1-small";

	static final List<String> GENRES = List.of("id", "name");
	static final List<String> MOVIES = List.of("id", "title", "year", "rank");
	static final List<String> DIRECTORS = List.of("id", "first_name", "last_name");
	static final List<String> ACTORS = List.of("id", "first_name", "last_name", "gender");
	static final List<String> MOVIES_DIRECTORS = List.of("director_id", "movie_id");
	static final List<String> MOVIES_GENRES = List.of("movie_id", "genre_id");
	static final List<String> DIRECTORS_GENRES = List.of("director_id", "genre_id", "prob");
	static final List<String> ROLES = List.of("actor_id", "movie_id", "role");

	private final Map<Integer, Movie> movies;
	private final Map<Integer, Genre> genres;
	private final Map<Integer, Director> directors;
	private final Map<Integer, Actor> actors;
	private final List<Role> roles;
	private final List<DirectorGenre> directorGenres;

	public MovieRepository() {
		this(DataSet.of(DATA_VERSION));
	}

	public MovieRepository(DataSet data) {
		genres = loadGenres(data);
		movies = loadMovies(data);
		directors = loadDirectors(data);
		actors = loadActors(data);
		linkMoviesDirectors(data);
		linkMoviesGenres(data);
		roles = loadRoles(data);
		directorGenres = loadDirectorGenres(data);
	}

	private static Map<Integer, Genre> loadGenres(DataSet data) {
		Map<Integer, Genre> result = new HashMap<>();
		forEachRow(data, "genres.tsv.gz", GENRES, f ->
				result.put(Integer.parseInt(f[0]), new Genre(Integer.parseInt(f[0]), f[1])));
		return result;
	}

	private static Map<Integer, Movie> loadMovies(DataSet data) {
		Map<Integer, Movie> result = new HashMap<>(1 << 19);
		forEachRow(data, "movies.tsv.gz", MOVIES, f -> {
			Movie m = new Movie();
			m.setId(Integer.parseInt(f[0]));
			m.setTitle(f[1]);
			m.setYear(f[2].isEmpty() ? 0 : Integer.parseInt(f[2]));
			m.setRank(parseRank(f[3]));
			result.put(m.getId(), m);
		});
		return result;
	}

	private static Map<Integer, Director> loadDirectors(DataSet data) {
		Map<Integer, Director> result = new HashMap<>(1 << 17);
		forEachRow(data, "directors.tsv.gz", DIRECTORS, f -> {
			Director d = new Director();
			d.setId(Integer.parseInt(f[0]));
			d.setFirstName(f[1]);
			d.setLastName(f[2]);
			result.put(d.getId(), d);
		});
		return result;
	}

	private static Map<Integer, Actor> loadActors(DataSet data) {
		Map<Integer, Actor> result = new HashMap<>(1 << 18);
		forEachRow(data, "actors.tsv.gz", ACTORS, f ->
				result.put(Integer.parseInt(f[0]), new Actor(Integer.parseInt(f[0]), f[1], f[2], f[3])));
		return result;
	}

	private void linkMoviesDirectors(DataSet data) {
		forEachRow(data, "movies_directors.tsv.gz", MOVIES_DIRECTORS, f -> {
			Director d = directors.get(Integer.parseInt(f[0]));
			Movie m = movies.get(Integer.parseInt(f[1]));
			if (m != null && d != null) {
				m.getDirectors().add(d);
			}
		});
	}

	private void linkMoviesGenres(DataSet data) {
		forEachRow(data, "movies_genres.tsv.gz", MOVIES_GENRES, f -> {
			Movie m = movies.get(Integer.parseInt(f[0]));
			Genre g = genres.get(Integer.parseInt(f[1]));
			if (m != null && g != null) {
				m.getGenres().add(g);
			}
		});
	}

	private static List<Role> loadRoles(DataSet data) {
		List<Role> result = new ArrayList<>(1 << 21);
		forEachRow(data, "roles.tsv.gz", ROLES, f -> result.add(new Role(
				Integer.parseInt(f[0]), Integer.parseInt(f[1]), f[2])));
		return result;
	}

	private static List<DirectorGenre> loadDirectorGenres(DataSet data) {
		List<DirectorGenre> result = new ArrayList<>(1 << 18);
		forEachRow(data, "directors_genres.tsv.gz", DIRECTORS_GENRES, f -> result.add(new DirectorGenre(
				Integer.parseInt(f[0]), Integer.parseInt(f[1]),
				f[2].isEmpty() ? 0.0 : Double.parseDouble(f[2]))));
		return result;
	}

	/** Пустой рейтинг и 0.0 — «нет рейтинга», {@code null}. */
	static Double parseRank(String raw) {
		if (raw.isEmpty()) {
			return null;
		}
		double r = Double.parseDouble(raw);
		return r == 0.0 ? null : r;
	}

	private static void forEachRow(DataSet data, String file, List<String> columns, Consumer<String[]> consumer) {
		try (Stream<String[]> rows = Tsv.rows(data.file(file), columns)) {
			rows.forEach(consumer);
		}
	}
}
