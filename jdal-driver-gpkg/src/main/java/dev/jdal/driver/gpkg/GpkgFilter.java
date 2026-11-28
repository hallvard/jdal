package dev.jdal.driver.gpkg;

import dev.jdal.sql.DatabaseFilter;
import java.sql.Connection;
import java.sql.SQLException;
import org.sqlite.Function;

/** How attribute filters are preselected in SQLite. */
final class GpkgFilter implements DatabaseFilter.Dialect {

  static final GpkgFilter DIALECT = new GpkgFilter();

  private static final String FOLD = "jdal_fold";

  private GpkgFilter() {}

  /** SQLite only ignores the case of ASCII letters, so OGR SQL's folding is added as a function. */
  static void register(Connection connection) throws SQLException {
    Function.create(
        connection,
        FOLD,
        new Function() {
          @Override
          protected void xFunc() throws SQLException {
            String text = value_text(0);
            if (text == null) result();
            else result(folded(text));
          }
        });
  }

  /** Equal for two texts exactly when {@link String#compareToIgnoreCase} finds them equal. */
  private static String folded(String text) {
    var out = new StringBuilder(text.length());
    text.codePoints()
        .forEach(c -> out.appendCodePoint(Character.toLowerCase(Character.toUpperCase(c))));
    return out.toString();
  }

  @Override
  public String fold(String expression) {
    return FOLD + "(" + expression + ")";
  }

  @Override
  public boolean canFold(String literal) {
    return true;
  }

  @Override
  public String like(String column) {
    return column + " LIKE ?"; // ignores the case of ASCII letters: wider than needed
  }
}
