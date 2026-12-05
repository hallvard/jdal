import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldType;
import dev.jdal.styling.StyleSheet;
import dev.jdal.styling.Styles;
import dev.jdal.styling.WriteOptions;
import dev.jdal.styling.svg.Legend;
import dev.jdal.styling.svg.LegendOptions;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** SLD to MapLibre style and SVG legend, until jdal has a command for it. Run by run.sh. */
public class Convert {
  public static void main(String[] args) throws Exception {
    var read = Styles.read(args[0]);
    StyleSheet style = read.value();
    var boreholes =
        FeatureType.of(
            "geotekniskborehull",
            List.of(FieldDefn.of("antallBorehullUndersøkelser", FieldType.INTEGER)));
    var written =
        Styles.format("maplibre")
            .write(style, new WriteOptions(Map.of("geotekniskborehull", boreholes), 63, null));
    var legend = Legend.write(style, LegendOptions.DEFAULT);
    Path out = Path.of(args[1]);
    Files.write(out.resolve("nadag-jdal.json"), written.value());
    Files.writeString(out.resolve("legend.svg"), legend.value());
    read.notes().forEach(n -> System.out.println("read: " + n));
    written.notes().forEach(n -> System.out.println("write: " + n));
    legend.notes().forEach(n -> System.out.println("legend: " + n));
  }
}
