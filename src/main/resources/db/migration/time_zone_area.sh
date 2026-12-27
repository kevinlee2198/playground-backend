#!/usr/bin/env bash
# Writes R__time_zone_area.sql, the map that says which time zone a place is in. Needs curl and Docker.
# For a newer map, set RELEASE and SHA256 from
# https://github.com/evansiroky/timezone-boundary-builder/releases (asset timezones-1970.geojson.zip) and run it.
set -euo pipefail

RELEASE=2026f
SHA256=68e52c459f6d5c71566a92e7a451680ca4ce2ac026953c4e5dc6b2411a3b717f
SOURCE="https://github.com/evansiroky/timezone-boundary-builder/releases/download/$RELEASE/timezones-1970.geojson.zip"

target="$(cd "$(dirname "$0")" && pwd)/R__time_zone_area.sql"
work="$(mktemp -d)"
container="time-zone-area-$$"
trap 'docker rm -f "$container" >/dev/null 2>&1 || true; rm -rf "$work"' EXIT

curl -fsSL -o "$work/map.zip" "$SOURCE"
echo "$SHA256  $work/map.zip" | sha256sum --check --quiet

docker run -d --name "$container" -e POSTGRES_PASSWORD=unused postgis/postgis:18-3.6 >/dev/null
until docker exec "$container" pg_isready -q -h localhost -U postgres; do sleep 1; done
gzip -dc <"$work/map.zip" | docker exec -i "$container" sh -c 'cat >/tmp/map.json'

{
    cat <<SQL
-- The time zones of the world as simplified areas. Made by time_zone_area.sh: do not edit by hand.
--
-- Contains information from timezone-boundary-builder, release $RELEASE, "same since 1970", without oceans
-- ($SOURCE),
-- which is made from OpenStreetMap data, (c) OpenStreetMap contributors (https://www.openstreetmap.org/copyright).
-- Changes: borders simplified to about 0.01 degrees, areas cut into pieces, coordinates rounded to 4 decimals.
-- This file is made available under the Open Database License 1.0: https://opendatacommons.org/licenses/odbl/1-0/

DELETE FROM time_zone_area;

INSERT INTO time_zone_area (tzid, area)
SELECT tzid, ST_SetSRID(ST_GeomFromTWKB(decode(twkb, 'base64')), 4326)
FROM (VALUES
SQL
    docker exec -i "$container" psql -U postgres -v ON_ERROR_STOP=1 -qAt <<'SQL'
SET client_min_messages = warning;
CREATE EXTENSION IF NOT EXISTS postgis;
WITH zone AS (
    SELECT feature -> 'properties' ->> 'tzid' AS tzid, ST_GeomFromGeoJSON(feature ->> 'geometry') AS area
    FROM json_array_elements(pg_read_file('/tmp/map.json')::json -> 'features') AS feature
), simplified AS (
    SELECT tzid, ST_CoverageSimplify(area, 0.01) OVER () AS area FROM zone
), piece AS (
    SELECT tzid, translate(encode(ST_AsTWKB(ST_Subdivide(area, 256), 4), 'base64'), E'\n', '') AS twkb FROM simplified
)
SELECT string_agg(format('(%L,%L)', tzid, twkb), E',\n' ORDER BY tzid, twkb COLLATE "C") FROM piece;
SQL
    echo ") AS piece (tzid, twkb);"
} >"$work/R__time_zone_area.sql"

mv "$work/R__time_zone_area.sql" "$target"
