# NGU's look

Adapted from the MapLibre styles of NGU's OGC API "Grunnundersøkelser - utvidet full model"
(`https://geo.ngu.no/api/features/grunnundersokelser_utvidet/styles/{geotekniskunders,geotekniskborehull}?f=mbs`,
2026-12-05). Changed: background and hidden layers are left out, the layers have titles for the
legend, and investigation areas are shown from zoom 10 up to 15 (`minzoom`, `maxzoom`; MapLibre's
zoom levels, which are one less than Leaflet's, so the map view shows them at its zoom 11 to 15).

The borehole icon is in NGU's sprite, which the server fetches from NGU when it starts.

© NGU, <https://www.ngu.no/>. Norwegian License for Open Government Data (NLOD) 2.0,
<https://data.norge.no/nlod/en/2.0/>.
