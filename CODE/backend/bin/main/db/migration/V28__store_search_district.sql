-- FoodRescue uses familiar HCMC search areas. Unknown or conflicting components have no district.
CREATE FUNCTION foodrescue_district_code(address_text text) RETURNS text
LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE AS $$
    WITH components AS (
        SELECT lower(regexp_replace(translate(normalize(trim(part), NFD), 'Đđ', 'Dd'),
                                    U&'[\0300-\036f]', '', 'g')) AS part
        FROM regexp_split_to_table(address_text, '[,;]') AS parts(part)
    ), keys AS (
        SELECT regexp_replace(part, '^(quan|q)[.[:space:]]*0*', 'q') AS numbered,
               regexp_replace(regexp_replace(part, '^(quan|huyen|thanh pho|tp|q|h)[.[:space:]]+', ''), '[[:space:]]+', '_', 'g') AS named
        FROM components
    ), matches AS (
        SELECT CASE WHEN numbered ~ '^q(1|3|4|5|6|7|8|10|11|12)$' THEN upper(numbered)
                    WHEN named IN ('binh_thanh', 'binh_tan', 'go_vap', 'phu_nhuan', 'tan_binh', 'tan_phu', 'thu_duc', 'binh_chanh', 'can_gio', 'cu_chi', 'hoc_mon', 'nha_be') THEN upper(named) END AS code
        FROM keys
    )
    SELECT CASE WHEN count(DISTINCT code) = 1 THEN min(code) END FROM matches
$$;

-- Existing records, direct SQL seeds and subsequently approved address edits use the same rule.
ALTER TABLE store ADD COLUMN district_code text GENERATED ALWAYS AS (foodrescue_district_code(address)) STORED;
CREATE INDEX ix_store_active_district ON store (district_code) WHERE status = 'ACTIVE';
