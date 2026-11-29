-- DROP SCHEMA grunnundersokelser;

CREATE SCHEMA grunnundersokelser AUTHORIZATION visningsbruker;
-- grunnundersokelser.akvifertype definition

-- Drop table

-- DROP TABLE grunnundersokelser.akvifertype;

CREATE TABLE grunnundersokelser.akvifertype (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT akvifertype_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.deformasjonobservasjonkode definition

-- Drop table

-- DROP TABLE grunnundersokelser.deformasjonobservasjonkode;

CREATE TABLE grunnundersokelser.deformasjonobservasjonkode (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT deformasjonobservasjonkode_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.feltunderstypekode definition

-- Drop table

-- DROP TABLE grunnundersokelser.feltunderstypekode;

CREATE TABLE grunnundersokelser.feltunderstypekode (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT feltunderstypekode_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.geotekniskboreobservasjonskode definition

-- Drop table

-- DROP TABLE grunnundersokelser.geotekniskboreobservasjonskode;

CREATE TABLE grunnundersokelser.geotekniskboreobservasjonskode (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT geotekniskboreobservasjonskode_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.geotekniskfeltundersmetodekode definition

-- Drop table

-- DROP TABLE grunnundersokelser.geotekniskfeltundersmetodekode;

CREATE TABLE grunnundersokelser.geotekniskfeltundersmetodekode (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT geotekniskfeltundersmetodekode_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.geotekniskgrunnvannobservasjonkode definition

-- Drop table

-- DROP TABLE grunnundersokelser.geotekniskgrunnvannobservasjonkode;

CREATE TABLE grunnundersokelser.geotekniskgrunnvannobservasjonkode (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT geotekniskgrunnvannobservasjonkode_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.geotekniskmetodekode definition

-- Drop table

-- DROP TABLE grunnundersokelser.geotekniskmetodekode;

CREATE TABLE grunnundersokelser.geotekniskmetodekode (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT geotekniskmetodekode_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.geotekniskstoppkode definition

-- Drop table

-- DROP TABLE grunnundersokelser.geotekniskstoppkode;

CREATE TABLE grunnundersokelser.geotekniskstoppkode (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT geotekniskstoppkode_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.geotekniskundersokelsegrense definition

-- Drop table

-- DROP TABLE grunnundersokelser.geotekniskundersokelsegrense;

CREATE TABLE grunnundersokelser.geotekniskundersokelsegrense (
	objid int4 NOT NULL,
	objtype text DEFAULT 'GeotekniskUndersøkelseGrense'::text NULL,
	grense public.geometry(geometry, 25833) NOT NULL,
	CONSTRAINT enforce_dims_grense CHECK ((st_ndims(grense) = 2)),
	CONSTRAINT enforce_srid_grense CHECK ((st_srid(grense) = 25833)),
	CONSTRAINT geotekniskundersokelsegrense_pkey PRIMARY KEY (objid)
);


-- grunnundersokelser.gjennomboretmedium definition

-- Drop table

-- DROP TABLE grunnundersokelser.gjennomboretmedium;

CREATE TABLE grunnundersokelser.gjennomboretmedium (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT gjennomboretmedium_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.hovedlagklassifisering definition

-- Drop table

-- DROP TABLE grunnundersokelser.hovedlagklassifisering;

CREATE TABLE grunnundersokelser.hovedlagklassifisering (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT hovedlagklassifisering_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.hydrauliskkonduktivitet definition

-- Drop table

-- DROP TABLE grunnundersokelser.hydrauliskkonduktivitet;

CREATE TABLE grunnundersokelser.hydrauliskkonduktivitet (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT hydrauliskkonduktivitet_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.klassifiseringsmetode definition

-- Drop table

-- DROP TABLE grunnundersokelser.klassifiseringsmetode;

CREATE TABLE grunnundersokelser.klassifiseringsmetode (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT klassifiseringsmetode_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.kvalitetborlengdetilberg definition

-- Drop table

-- DROP TABLE grunnundersokelser.kvalitetborlengdetilberg;

CREATE TABLE grunnundersokelser.kvalitetborlengdetilberg (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT kvalitetborlengdetilberg_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.kvikkleirepavisningkode definition

-- Drop table

-- DROP TABLE grunnundersokelser.kvikkleirepavisningkode;

CREATE TABLE grunnundersokelser.kvikkleirepavisningkode (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT kvikkleirepavisningkode_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.lagposisjon definition

-- Drop table

-- DROP TABLE grunnundersokelser.lagposisjon;

CREATE TABLE grunnundersokelser.lagposisjon (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT lagposisjon_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.malemetode definition

-- Drop table

-- DROP TABLE grunnundersokelser.malemetode;

CREATE TABLE grunnundersokelser.malemetode (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT malemetode_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.malemetodehoyde definition

-- Drop table

-- DROP TABLE grunnundersokelser.malemetodehoyde;

CREATE TABLE grunnundersokelser.malemetodehoyde (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT malemetodehoyde_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.nadag_dokumenttype definition

-- Drop table

-- DROP TABLE grunnundersokelser.nadag_dokumenttype;

CREATE TABLE grunnundersokelser.nadag_dokumenttype (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT nadag_dokumenttype_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.nadag_hoyderef definition

-- Drop table

-- DROP TABLE grunnundersokelser.nadag_hoyderef;

CREATE TABLE grunnundersokelser.nadag_hoyderef (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT nadag_hoyderef_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.nedpressingskapasitet definition

-- Drop table

-- DROP TABLE grunnundersokelser.nedpressingskapasitet;

CREATE TABLE grunnundersokelser.nedpressingskapasitet (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT nedpressingskapasitet_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.poretrykkmalekategori definition

-- Drop table

-- DROP TABLE grunnundersokelser.poretrykkmalekategori;

CREATE TABLE grunnundersokelser.poretrykkmalekategori (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT poretrykkmalekategori_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.provetakingtype definition

-- Drop table

-- DROP TABLE grunnundersokelser.provetakingtype;

CREATE TABLE grunnundersokelser.provetakingtype (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT provetakingtype_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.representasjonkvalitet definition

-- Drop table

-- DROP TABLE grunnundersokelser.representasjonkvalitet;

CREATE TABLE grunnundersokelser.representasjonkvalitet (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT representasjonkvalitet_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.sondekvalitetsklasse definition

-- Drop table

-- DROP TABLE grunnundersokelser.sondekvalitetsklasse;

CREATE TABLE grunnundersokelser.sondekvalitetsklasse (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT sondekvalitetsklasse_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.synbarhet definition

-- Drop table

-- DROP TABLE grunnundersokelser.synbarhet;

CREATE TABLE grunnundersokelser.synbarhet (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT synbarhet_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.tolkningmetodekode definition

-- Drop table

-- DROP TABLE grunnundersokelser.tolkningmetodekode;

CREATE TABLE grunnundersokelser.tolkningmetodekode (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT tolkningmetodekode_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.vannprovekilde definition

-- Drop table

-- DROP TABLE grunnundersokelser.vannprovekilde;

CREATE TABLE grunnundersokelser.vannprovekilde (
	identifier text NOT NULL,
	description text NULL,
	CONSTRAINT vannprovekilde_pkey PRIMARY KEY (identifier)
);


-- grunnundersokelser.geotekniskborehull definition

-- Drop table

-- DROP TABLE grunnundersokelser.geotekniskborehull;

CREATE TABLE grunnundersokelser.geotekniskborehull (
	lokalid text NOT NULL,
	objtype text DEFAULT 'GeotekniskBorehull'::text NULL,
	datafangstdato timestamptz NULL,
	digitaliseringsmalestokk int4 NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	malemetode text NULL,
	malemetodehoyde text NULL,
	noyaktighet int4 NULL,
	noyaktighethoyde int4 NULL,
	oppdateringsdato timestamptz NULL,
	antallborehullundersokelser int4 NULL,
	beskrivelse text NULL,
	borlengdekvalitet text NULL,
	borlengdetilberg float8 NULL,
	posisjon public.geometry(geometry, 25833) NOT NULL,
	borenr text NULL,
	hoyde float8 NULL,
	hoydereferanse text NULL,
	opprettetdato timestamptz NOT NULL,
	eksternid text NULL,
	eksternnavnerom text NULL,
	eksternversjonid text NULL,
	eksternleveringdato timestamptz NULL,
	kvikkleirepavisning text NULL,
	opprinneliggeotekniskundersid text NULL,
	opphav text NULL,
	maksboretlengde float8 NULL,
	CONSTRAINT enforce_dims_posisjon CHECK ((st_ndims(posisjon) = 2)),
	CONSTRAINT enforce_srid_posisjon CHECK ((st_srid(posisjon) = 25833)),
	CONSTRAINT geotekniskborehull_pkey PRIMARY KEY (lokalid),
	CONSTRAINT geotekniskborehull_borlengdekvalitet_fkey FOREIGN KEY (borlengdekvalitet) REFERENCES grunnundersokelser.kvalitetborlengdetilberg(identifier),
	CONSTRAINT geotekniskborehull_hoydereferanse_fkey FOREIGN KEY (hoydereferanse) REFERENCES grunnundersokelser.nadag_hoyderef(identifier),
	CONSTRAINT geotekniskborehull_kvikkleirepavisning_fkey FOREIGN KEY (kvikkleirepavisning) REFERENCES grunnundersokelser.kvikkleirepavisningkode(identifier),
	CONSTRAINT geotekniskborehull_malemetode_fkey FOREIGN KEY (malemetode) REFERENCES grunnundersokelser.malemetode(identifier),
	CONSTRAINT geotekniskborehull_malemetodehoyde_fkey FOREIGN KEY (malemetodehoyde) REFERENCES grunnundersokelser.malemetodehoyde(identifier)
);


-- grunnundersokelser.geotekniskborehull_gjennomboretmedium definition

-- Drop table

-- DROP TABLE grunnundersokelser.geotekniskborehull_gjennomboretmedium;

CREATE TABLE grunnundersokelser.geotekniskborehull_gjennomboretmedium (
	geotekniskborehull_fk text NOT NULL,
	gjennomboretmedium_fk text NOT NULL,
	CONSTRAINT geotekniskborehull_gjennomboretmedium_pkey PRIMARY KEY (geotekniskborehull_fk, gjennomboretmedium_fk),
	CONSTRAINT geotekniskborehull_gjennomboretmediu_geotekniskborehull_fk_fkey FOREIGN KEY (geotekniskborehull_fk) REFERENCES grunnundersokelser.geotekniskborehull(lokalid),
	CONSTRAINT geotekniskborehull_gjennomboretmediu_gjennomboretmedium_fk_fkey FOREIGN KEY (gjennomboretmedium_fk) REFERENCES grunnundersokelser.gjennomboretmedium(identifier)
);
CREATE INDEX geotekniskborehull_gjennomboretmedium_geotekniskborehull_fk_idx ON grunnundersokelser.geotekniskborehull_gjennomboretmedium USING btree (geotekniskborehull_fk);
CREATE INDEX geotekniskborehull_gjennomboretmedium_gjennomboretmedium_fk_idx ON grunnundersokelser.geotekniskborehull_gjennomboretmedium USING btree (gjennomboretmedium_fk);


-- grunnundersokelser.geotekniskborehullunders definition

-- Drop table

-- DROP TABLE grunnundersokelser.geotekniskborehullunders;

CREATE TABLE grunnundersokelser.geotekniskborehullunders (
	lokalid text NOT NULL,
	objtype text DEFAULT 'GeotekniskBorehullUnders'::text NULL,
	datafangstdato timestamptz NULL,
	digitaliseringsmalestokk int4 NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	malemetode text NULL,
	malemetodehoyde text NULL,
	noyaktighet int4 NULL,
	noyaktighethoyde int4 NULL,
	oppdateringsdato timestamptz NULL,
	posisjon public.geometry(geometry, 25833) NOT NULL,
	borebeskrivelse text NULL,
	borehullforlop public.geometry(geometry, 25833) NULL,
	boretazimuth float8 NULL,
	borethelningsgrad float8 NULL,
	boretlengde float8 NULL,
	borlengdekvalitet text NULL,
	borlengdetilberg float8 NULL,
	dybdefragittposisjon float8 NULL,
	dybdefravannoverflaten float8 NULL,
	lenketiltileggsinfo text NULL,
	opphav text NULL,
	undersokelseslutt timestamptz NULL,
	undersokelsestart timestamptz NULL,
	verforholdvedboring text NULL,
	hoyde float8 NULL,
	hoydereferanse text NULL,
	undersokelsenr text NULL,
	eksternid text NULL,
	eksternnavnerom text NULL,
	eksternversjonid text NULL,
	eksternleveringdato timestamptz NULL,
	opprettetdato timestamptz NOT NULL,
	geotekniskmetode text NOT NULL,
	dybdegrunnvannstand float8 NULL,
	forboretdiameter float8 NULL,
	forboretlengde float8 NULL,
	forboringmetode text NULL,
	stoppkode text NULL,
	forboretstartlengde float8 NULL,
	underspkt_fk text NULL,
	CONSTRAINT enforce_dims_borehullforlop CHECK ((st_ndims(borehullforlop) = 2)),
	CONSTRAINT enforce_dims_posisjon CHECK ((st_ndims(posisjon) = 2)),
	CONSTRAINT enforce_srid_borehullforlop CHECK ((st_srid(borehullforlop) = 25833)),
	CONSTRAINT enforce_srid_posisjon CHECK ((st_srid(posisjon) = 25833)),
	CONSTRAINT geotekniskborehullunders_pkey PRIMARY KEY (lokalid),
	CONSTRAINT geotekniskborehullunders_borlengdekvalitet_fkey FOREIGN KEY (borlengdekvalitet) REFERENCES grunnundersokelser.kvalitetborlengdetilberg(identifier),
	CONSTRAINT geotekniskborehullunders_geotekniskmetode_fkey FOREIGN KEY (geotekniskmetode) REFERENCES grunnundersokelser.geotekniskmetodekode(identifier),
	CONSTRAINT geotekniskborehullunders_hoydereferanse_fkey FOREIGN KEY (hoydereferanse) REFERENCES grunnundersokelser.nadag_hoyderef(identifier),
	CONSTRAINT geotekniskborehullunders_malemetode_fkey FOREIGN KEY (malemetode) REFERENCES grunnundersokelser.malemetode(identifier),
	CONSTRAINT geotekniskborehullunders_malemetodehoyde_fkey FOREIGN KEY (malemetodehoyde) REFERENCES grunnundersokelser.malemetodehoyde(identifier),
	CONSTRAINT geotekniskborehullunders_stoppkode_fkey FOREIGN KEY (stoppkode) REFERENCES grunnundersokelser.geotekniskstoppkode(identifier),
	CONSTRAINT geotekniskborehullunders_underspkt_fk_fkey FOREIGN KEY (underspkt_fk) REFERENCES grunnundersokelser.geotekniskborehull(lokalid)
);
CREATE INDEX geotekniskborehullunders_borlengdetilberg_idx ON grunnundersokelser.geotekniskborehullunders USING btree (borlengdetilberg);
CREATE INDEX geotekniskborehullunders_underspkt_fk_idx ON grunnundersokelser.geotekniskborehullunders USING btree (underspkt_fk);


-- grunnundersokelser.geotekniskproveserie definition

-- Drop table

-- DROP TABLE grunnundersokelser.geotekniskproveserie;

CREATE TABLE grunnundersokelser.geotekniskproveserie (
	lokalid text NOT NULL,
	objtype text DEFAULT 'GeotekniskPrøveserie'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	provetype text NULL,
	densitetprovetaking float8 NULL,
	miljotekniskundersokelse text NULL,
	provegrop bool NULL,
	provegropkun bool NULL,
	skovelprove bool NULL,
	skovelprovekun bool NULL,
	eromrort bool NULL,
	eruforstyrret bool NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT geotekniskproveserie_pkey PRIMARY KEY (lokalid),
	CONSTRAINT geotekniskproveserie_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT geotekniskproveserie_provetype_fkey FOREIGN KEY (provetype) REFERENCES grunnundersokelser.provetakingtype(identifier)
);
CREATE INDEX geotekniskproveserie_geotekniskborehullunders_fk_idx ON grunnundersokelser.geotekniskproveserie USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.geotekniskproveseriedel definition

-- Drop table

-- DROP TABLE grunnundersokelser.geotekniskproveseriedel;

CREATE TABLE grunnundersokelser.geotekniskproveseriedel (
	proveseriedelid text NOT NULL,
	objtype text DEFAULT 'GeotekniskPrøveseriedel'::text NULL,
	provemetode text NULL,
	proveseriedelnavn text NULL,
	fralengde float8 NULL,
	tillengde float8 NULL,
	tilhorerproveserie_fk text NULL,
	CONSTRAINT geotekniskproveseriedel_pkey PRIMARY KEY (proveseriedelid),
	CONSTRAINT geotekniskproveseriedel_tilhorerproveserie_fk_fkey FOREIGN KEY (tilhorerproveserie_fk) REFERENCES grunnundersokelser.geotekniskproveserie(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX geotekniskproveseriedel_tilhorerproveserie_fk_idx ON grunnundersokelser.geotekniskproveseriedel USING btree (tilhorerproveserie_fk);


-- grunnundersokelser.geotekniskproveseriedeldata definition

-- Drop table

-- DROP TABLE grunnundersokelser.geotekniskproveseriedeldata;

CREATE TABLE grunnundersokelser.geotekniskproveseriedeldata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'GeotekniskPrøveseriedelData'::text NULL,
	lagposisjon text NULL,
	provemetode text NULL,
	aksieldeformasjon float8 NULL,
	skjerfasthetudrenert float8 NULL,
	detaljertlagsammensetning text NULL,
	skjerfasthetomrort float8 NULL,
	densitetprovetaking float8 NULL,
	eromrort bool NULL,
	labanalyse bool NULL,
	flytegrense float8 NULL,
	glodetap float8 NULL,
	plastitetsgrense float8 NULL,
	sensitivitet float8 NULL,
	skjerfasthetuforstyrret float8 NULL,
	boretlengde float8 NULL,
	vanninnhold float8 NULL,
	observasjonkode text NULL,
	observasjonmerknad text NULL,
	tilhorerproveseriedel_fk text NULL,
	CONSTRAINT geotekniskproveseriedeldata_pkey PRIMARY KEY (objid),
	CONSTRAINT geotekniskproveseriedeldata_lagposisjon_fkey FOREIGN KEY (lagposisjon) REFERENCES grunnundersokelser.lagposisjon(identifier),
	CONSTRAINT geotekniskproveseriedeldata_tilhorerproveseriedel_fk_fkey FOREIGN KEY (tilhorerproveseriedel_fk) REFERENCES grunnundersokelser.geotekniskproveseriedel(proveseriedelid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX geotekniskproveseriedeldata_tilhorerproveseriedel_fk_idx ON grunnundersokelser.geotekniskproveseriedeldata USING btree (tilhorerproveseriedel_fk);


-- grunnundersokelser.geotekniskunders definition

-- Drop table

-- DROP TABLE grunnundersokelser.geotekniskunders;

CREATE TABLE grunnundersokelser.geotekniskunders (
	lokalid text NOT NULL,
	objtype text DEFAULT 'GeotekniskUnders'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	oppdateringsdato timestamptz NULL,
	beskrivelse text NULL,
	omrade public.geometry(geometry, 25833) NULL,
	oppdragsgiver text NULL,
	oppdragstaker text NULL,
	prosjektnavn text NULL,
	undersokelseperiodefra timestamptz NULL,
	sammensattomrade public.geometry(geometry, 25833) NULL,
	undersokelseperiodetil timestamptz NULL,
	eksternid text NULL,
	eksternnavnerom text NULL,
	eksternversjonid text NULL,
	eksternleveringdato timestamptz NULL,
	representasjonkvalitet text NULL,
	opprettetdato timestamptz NOT NULL,
	prosjektnr text NULL,
	opphav text NULL,
	undersokelsearantatt int4 NULL,
	CONSTRAINT enforce_dims_omrade CHECK ((st_ndims(omrade) = 2)),
	CONSTRAINT enforce_dims_sammensattomrade CHECK ((st_ndims(sammensattomrade) = 2)),
	CONSTRAINT enforce_srid_omrade CHECK ((st_srid(omrade) = 25833)),
	CONSTRAINT enforce_srid_sammensattomrade CHECK ((st_srid(sammensattomrade) = 25833)),
	CONSTRAINT geotekniskunders_pkey PRIMARY KEY (lokalid),
	CONSTRAINT geotekniskunders_representasjonkvalitet_fkey FOREIGN KEY (representasjonkvalitet) REFERENCES grunnundersokelser.representasjonkvalitet(identifier)
);


-- grunnundersokelser.graveprove definition

-- Drop table

-- DROP TABLE grunnundersokelser.graveprove;

CREATE TABLE grunnundersokelser.graveprove (
	lokalid text NOT NULL,
	objtype text DEFAULT 'GravePrøve'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	provetype text NULL,
	densitetprovetaking float8 NULL,
	miljotekniskundersokelse text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT graveprove_pkey PRIMARY KEY (lokalid),
	CONSTRAINT graveprove_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT graveprove_provetype_fkey FOREIGN KEY (provetype) REFERENCES grunnundersokelser.provetakingtype(identifier)
);
CREATE INDEX graveprove_geotekniskborehullunders_fk_idx ON grunnundersokelser.graveprove USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.grunnvannmaling definition

-- Drop table

-- DROP TABLE grunnundersokelser.grunnvannmaling;

CREATE TABLE grunnundersokelser.grunnvannmaling (
	lokalid text NOT NULL,
	objtype text DEFAULT 'GrunnvannMåling'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	insituteststarttidspunkt timestamptz NULL,
	insitutestslutttidspunkt timestamptz NULL,
	erlangtidsobservasjon bool NOT NULL,
	filterdyp float8 NULL,
	filterlengde float8 NULL,
	filtertype text NULL,
	grunnvannakvifer text NULL,
	rorbunn float8 NULL,
	rortopp float8 NULL,
	rortype text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT grunnvannmaling_pkey PRIMARY KEY (lokalid),
	CONSTRAINT grunnvannmaling_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT grunnvannmaling_grunnvannakvifer_fkey FOREIGN KEY (grunnvannakvifer) REFERENCES grunnundersokelser.akvifertype(identifier)
);
CREATE INDEX grunnvannmaling_geotekniskborehullunders_fk_idx ON grunnundersokelser.grunnvannmaling USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.hydraulisktest definition

-- Drop table

-- DROP TABLE grunnundersokelser.hydraulisktest;

CREATE TABLE grunnundersokelser.hydraulisktest (
	lokalid text NOT NULL,
	objtype text DEFAULT 'HydrauliskTest'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	insituteststarttidspunkt timestamptz NULL,
	insitutestslutttidspunkt timestamptz NULL,
	rorbunn float8 NULL,
	rortopp float8 NULL,
	rortype text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT hydraulisktest_pkey PRIMARY KEY (lokalid),
	CONSTRAINT hydraulisktest_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid)
);
CREATE INDEX hydraulisktest_geotekniskborehullunders_fk_idx ON grunnundersokelser.hydraulisktest USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.kanneprove definition

-- Drop table

-- DROP TABLE grunnundersokelser.kanneprove;

CREATE TABLE grunnundersokelser.kanneprove (
	lokalid text NOT NULL,
	objtype text DEFAULT 'KannePrøve'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	provetype text NULL,
	densitetprovetaking float8 NULL,
	miljotekniskundersokelse text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT kanneprove_pkey PRIMARY KEY (lokalid),
	CONSTRAINT kanneprove_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT kanneprove_provetype_fkey FOREIGN KEY (provetype) REFERENCES grunnundersokelser.provetakingtype(identifier)
);
CREATE INDEX kanneprove_geotekniskborehullunders_fk_idx ON grunnundersokelser.kanneprove USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.kjerneboring definition

-- Drop table

-- DROP TABLE grunnundersokelser.kjerneboring;

CREATE TABLE grunnundersokelser.kjerneboring (
	lokalid text NOT NULL,
	objtype text DEFAULT 'KjerneBoring'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	provetype text NULL,
	densitetprovetaking float8 NULL,
	miljotekniskundersokelse text NULL,
	borlengdekvalitet text NULL,
	borlengdetilberg float8 NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT kjerneboring_pkey PRIMARY KEY (lokalid),
	CONSTRAINT kjerneboring_borlengdekvalitet_fkey FOREIGN KEY (borlengdekvalitet) REFERENCES grunnundersokelser.kvalitetborlengdetilberg(identifier),
	CONSTRAINT kjerneboring_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT kjerneboring_provetype_fkey FOREIGN KEY (provetype) REFERENCES grunnundersokelser.provetakingtype(identifier)
);
CREATE INDEX kjerneboring_borlengdetilberg_idx ON grunnundersokelser.kjerneboring USING btree (borlengdetilberg);
CREATE INDEX kjerneboring_geotekniskborehullunders_fk_idx ON grunnundersokelser.kjerneboring USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.kjerneboringdata definition

-- Drop table

-- DROP TABLE grunnundersokelser.kjerneboringdata;

CREATE TABLE grunnundersokelser.kjerneboringdata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'KjerneBoringData'::text NULL,
	boretlengde float8 NULL,
	forvitringsgrad text NULL,
	geologiskmaterialtekst text NULL,
	geologiskmaterialtype text NULL,
	kjerneopptak_prosent int4 NULL,
	materialstruktur text NULL,
	observasjonkode text NULL,
	observasjonmerknad text NULL,
	opptrekk text NULL,
	qverdi_ja float8 NULL,
	qverdi_jn float8 NULL,
	qverdi_jr float8 NULL,
	qverdi_jw float8 NULL,
	qverdi_q float8 NULL,
	qverdi_qerberegnet bool NULL,
	qverdi_rqd float8 NULL,
	qverdi_srf float8 NULL,
	rockmassrating int4 NULL,
	ruhetsindeks int4 NULL,
	sprekkefrekvens float8 NULL,
	sprekkematerialtekst text NULL,
	sprekkematerialtype text NULL,
	strokfall_fall int4 NULL,
	strokfall_strok int4 NULL,
	tilhorerkjerneboring_fk text NULL,
	CONSTRAINT kjerneboringdata_pkey PRIMARY KEY (objid),
	CONSTRAINT kjerneboringdata_tilhorerkjerneboring_fk_fkey FOREIGN KEY (tilhorerkjerneboring_fk) REFERENCES grunnundersokelser.kjerneboring(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX kjerneboringdata_tilhorerkjerneboring_fk_idx ON grunnundersokelser.kjerneboringdata USING btree (tilhorerkjerneboring_fk);


-- grunnundersokelser.kjerneprove definition

-- Drop table

-- DROP TABLE grunnundersokelser.kjerneprove;

CREATE TABLE grunnundersokelser.kjerneprove (
	lokalid text NOT NULL,
	objtype text DEFAULT 'KjernePrøve'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	provetype text NULL,
	densitetprovetaking float8 NULL,
	miljotekniskundersokelse text NULL,
	borlengdekvalitet text NULL,
	borlengdetilberg float8 NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT kjerneprove_pkey PRIMARY KEY (lokalid),
	CONSTRAINT kjerneprove_borlengdekvalitet_fkey FOREIGN KEY (borlengdekvalitet) REFERENCES grunnundersokelser.kvalitetborlengdetilberg(identifier),
	CONSTRAINT kjerneprove_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT kjerneprove_provetype_fkey FOREIGN KEY (provetype) REFERENCES grunnundersokelser.provetakingtype(identifier)
);
CREATE INDEX kjerneprove_geotekniskborehullunders_fk_idx ON grunnundersokelser.kjerneprove USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.kombinasjonsondering definition

-- Drop table

-- DROP TABLE grunnundersokelser.kombinasjonsondering;

CREATE TABLE grunnundersokelser.kombinasjonsondering (
	lokalid text NOT NULL,
	objtype text DEFAULT 'KombinasjonSondering'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	torvtykkelse float8 NULL,
	boretlengdeiberg float8 NULL,
	borlengdekvalitet text NULL,
	borlengdetilberg float8 NULL,
	makslast float8 NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT kombinasjonsondering_pkey PRIMARY KEY (lokalid),
	CONSTRAINT kombinasjonsondering_borlengdekvalitet_fkey FOREIGN KEY (borlengdekvalitet) REFERENCES grunnundersokelser.kvalitetborlengdetilberg(identifier),
	CONSTRAINT kombinasjonsondering_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid)
);
CREATE INDEX kombinasjonsondering_borlengdetilberg_idx ON grunnundersokelser.kombinasjonsondering USING btree (borlengdetilberg);
CREATE INDEX kombinasjonsondering_geotekniskborehullunders_fk_idx ON grunnundersokelser.kombinasjonsondering USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.kombinasjonsonderingdata definition

-- Drop table

-- DROP TABLE grunnundersokelser.kombinasjonsonderingdata;

CREATE TABLE grunnundersokelser.kombinasjonsonderingdata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'KombinasjonSonderingData'::text NULL,
	anvendtlast float8 NULL,
	boretlengde float8 NOT NULL,
	dreiemoment float8 NULL,
	nedpressinghastighet float8 NULL,
	nedpressingkraft float8 NULL,
	nedpressingtid int4 NULL,
	observasjonkode text NULL,
	observasjonmerknad text NULL,
	rotasjonhastighet float8 NULL,
	slagfrekvens float8 NULL,
	spylemengde float8 NULL,
	spyletrykk float8 NULL,
	kombinasjonsondering_fk text NULL,
	CONSTRAINT kombinasjonsonderingdata_pkey PRIMARY KEY (objid),
	CONSTRAINT kombinasjonsonderingdata_kombinasjonsondering_fk_fkey FOREIGN KEY (kombinasjonsondering_fk) REFERENCES grunnundersokelser.kombinasjonsondering(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX kombinasjonsonderingdata_kombinasjonsondering_fk_idx ON grunnundersokelser.kombinasjonsonderingdata USING btree (kombinasjonsondering_fk);


-- grunnundersokelser.miljoundersokelse definition

-- Drop table

-- DROP TABLE grunnundersokelser.miljoundersokelse;

CREATE TABLE grunnundersokelser.miljoundersokelse (
	lokalid text NOT NULL,
	objtype text DEFAULT 'MiljøUndersøkelse'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	provetype text NULL,
	densitetprovetaking float8 NULL,
	miljotekniskundersokelse text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT miljoundersokelse_pkey PRIMARY KEY (lokalid),
	CONSTRAINT miljoundersokelse_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT miljoundersokelse_provetype_fkey FOREIGN KEY (provetype) REFERENCES grunnundersokelser.provetakingtype(identifier)
);
CREATE INDEX miljoundersokelse_geotekniskborehullunders_fk_idx ON grunnundersokelser.miljoundersokelse USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.naverprove definition

-- Drop table

-- DROP TABLE grunnundersokelser.naverprove;

CREATE TABLE grunnundersokelser.naverprove (
	lokalid text NOT NULL,
	objtype text DEFAULT 'NaverPrøve'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	provetype text NULL,
	densitetprovetaking float8 NULL,
	miljotekniskundersokelse text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT naverprove_pkey PRIMARY KEY (lokalid),
	CONSTRAINT naverprove_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT naverprove_provetype_fkey FOREIGN KEY (provetype) REFERENCES grunnundersokelser.provetakingtype(identifier)
);
CREATE INDEX naverprove_geotekniskborehullunders_fk_idx ON grunnundersokelser.naverprove USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.overvakningdata definition

-- Drop table

-- DROP TABLE grunnundersokelser.overvakningdata;

CREATE TABLE grunnundersokelser.overvakningdata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'OvervåkningData'::text NULL,
	akvifer text NULL,
	maletidspunkt timestamptz NULL,
	nedrealarmniva float8 NULL,
	ovrealarmniva float8 NULL,
	maledato date NULL,
	observasjonmerknad text NULL,
	grunnvannmaling_fk text NULL,
	CONSTRAINT overvakningdata_pkey PRIMARY KEY (objid),
	CONSTRAINT overvakningdata_akvifer_fkey FOREIGN KEY (akvifer) REFERENCES grunnundersokelser.akvifertype(identifier),
	CONSTRAINT overvakningdata_grunnvannmaling_fk_fkey FOREIGN KEY (grunnvannmaling_fk) REFERENCES grunnundersokelser.grunnvannmaling(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX overvakningdata_grunnvannmaling_fk_idx ON grunnundersokelser.overvakningdata USING btree (grunnvannmaling_fk);


-- grunnundersokelser.platebelastning definition

-- Drop table

-- DROP TABLE grunnundersokelser.platebelastning;

CREATE TABLE grunnundersokelser.platebelastning (
	lokalid text NOT NULL,
	objtype text DEFAULT 'Platebelastning'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	insituteststarttidspunkt timestamptz NULL,
	insitutestslutttidspunkt timestamptz NULL,
	lasttrinnantall int4 NULL,
	arealplate float8 NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT platebelastning_pkey PRIMARY KEY (lokalid),
	CONSTRAINT platebelastning_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid)
);
CREATE INDEX platebelastning_geotekniskborehullunders_fk_idx ON grunnundersokelser.platebelastning USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.platebelastningdata definition

-- Drop table

-- DROP TABLE grunnundersokelser.platebelastningdata;

CREATE TABLE grunnundersokelser.platebelastningdata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'PlatebelastningData'::text NULL,
	tidfrastart int4 NULL,
	anvendtlast float8 NULL,
	nedpressinghastighet float8 NULL,
	deformasjon float8 NULL,
	platebelastning_fk text NULL,
	CONSTRAINT platebelastningdata_pkey PRIMARY KEY (objid),
	CONSTRAINT platebelastningdata_platebelastning_fk_fkey FOREIGN KEY (platebelastning_fk) REFERENCES grunnundersokelser.platebelastning(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX platebelastningdata_platebelastning_fk_idx ON grunnundersokelser.platebelastningdata USING btree (platebelastning_fk);


-- grunnundersokelser.poretrykkmaling definition

-- Drop table

-- DROP TABLE grunnundersokelser.poretrykkmaling;

CREATE TABLE grunnundersokelser.poretrykkmaling (
	lokalid text NOT NULL,
	objtype text DEFAULT 'PoretrykkMåling'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	insituteststarttidspunkt timestamptz NULL,
	insitutestslutttidspunkt timestamptz NULL,
	installasjontidspunkt timestamptz NULL,
	filterlengde float8 NULL,
	kotespiss float8 NULL,
	filtertype text NULL,
	rortoppfilter float8 NULL,
	rortoppslange float8 NULL,
	rortopp float8 NULL,
	rorbunn float8 NULL,
	malerspissnummer text NULL,
	malerkategori text NULL,
	malertype text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT poretrykkmaling_pkey PRIMARY KEY (lokalid),
	CONSTRAINT poretrykkmaling_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT poretrykkmaling_malerkategori_fkey FOREIGN KEY (malerkategori) REFERENCES grunnundersokelser.poretrykkmalekategori(identifier)
);
CREATE INDEX poretrykkmaling_geotekniskborehullunders_fk_idx ON grunnundersokelser.poretrykkmaling USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.ramprove definition

-- Drop table

-- DROP TABLE grunnundersokelser.ramprove;

CREATE TABLE grunnundersokelser.ramprove (
	lokalid text NOT NULL,
	objtype text DEFAULT 'RamPrøve'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	provetype text NULL,
	densitetprovetaking float8 NULL,
	miljotekniskundersokelse text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT ramprove_pkey PRIMARY KEY (lokalid),
	CONSTRAINT ramprove_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT ramprove_provetype_fkey FOREIGN KEY (provetype) REFERENCES grunnundersokelser.provetakingtype(identifier)
);
CREATE INDEX ramprove_geotekniskborehullunders_fk_idx ON grunnundersokelser.ramprove USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.sedimentprove definition

-- Drop table

-- DROP TABLE grunnundersokelser.sedimentprove;

CREATE TABLE grunnundersokelser.sedimentprove (
	lokalid text NOT NULL,
	objtype text DEFAULT 'SedimentPrøve'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	provetype text NULL,
	densitetprovetaking float8 NULL,
	miljotekniskundersokelse text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT sedimentprove_pkey PRIMARY KEY (lokalid),
	CONSTRAINT sedimentprove_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT sedimentprove_provetype_fkey FOREIGN KEY (provetype) REFERENCES grunnundersokelser.provetakingtype(identifier)
);
CREATE INDEX sedimentprove_geotekniskborehullunders_fk_idx ON grunnundersokelser.sedimentprove USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.skovlprove definition

-- Drop table

-- DROP TABLE grunnundersokelser.skovlprove;

CREATE TABLE grunnundersokelser.skovlprove (
	lokalid text NOT NULL,
	objtype text DEFAULT 'SkovlPrøve'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	provetype text NULL,
	densitetprovetaking float8 NULL,
	miljotekniskundersokelse text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT skovlprove_pkey PRIMARY KEY (lokalid),
	CONSTRAINT skovlprove_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT skovlprove_provetype_fkey FOREIGN KEY (provetype) REFERENCES grunnundersokelser.provetakingtype(identifier)
);
CREATE INDEX skovlprove_geotekniskborehullunders_fk_idx ON grunnundersokelser.skovlprove USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.statisksondering definition

-- Drop table

-- DROP TABLE grunnundersokelser.statisksondering;

CREATE TABLE grunnundersokelser.statisksondering (
	lokalid text NOT NULL,
	objtype text DEFAULT 'StatiskSondering'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	torvtykkelse float8 NULL,
	teleniva float8 NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT statisksondering_pkey PRIMARY KEY (lokalid),
	CONSTRAINT statisksondering_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid)
);
CREATE INDEX statisksondering_geotekniskborehullunders_fk_idx ON grunnundersokelser.statisksondering USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.statisksonderingdata definition

-- Drop table

-- DROP TABLE grunnundersokelser.statisksonderingdata;

CREATE TABLE grunnundersokelser.statisksonderingdata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'StatiskSonderingData'::text NULL,
	anvendtlast float8 NULL,
	boretlengde float8 NOT NULL,
	halveomdreininger float8 NULL,
	medslag bool NULL,
	nedpressingtid int4 NULL,
	nedsynkninghastighet float8 NULL,
	observasjonkode text NULL,
	observasjonmerknad text NULL,
	rotasjonhastighet float8 NULL,
	harrotasjon bool NULL,
	sidefriksjon float8 NULL,
	slagfrekvens float8 NULL,
	statisksondering_fk text NULL,
	CONSTRAINT statisksonderingdata_pkey PRIMARY KEY (objid),
	CONSTRAINT statisksonderingdata_statisksondering_fk_fkey FOREIGN KEY (statisksondering_fk) REFERENCES grunnundersokelser.statisksondering(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX statisksonderingdata_statisksondering_fk_idx ON grunnundersokelser.statisksonderingdata USING btree (statisksondering_fk);


-- grunnundersokelser.stempelprove definition

-- Drop table

-- DROP TABLE grunnundersokelser.stempelprove;

CREATE TABLE grunnundersokelser.stempelprove (
	lokalid text NOT NULL,
	objtype text DEFAULT 'StempelPrøve'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	provetype text NULL,
	densitetprovetaking float8 NULL,
	miljotekniskundersokelse text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT stempelprove_pkey PRIMARY KEY (lokalid),
	CONSTRAINT stempelprove_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT stempelprove_provetype_fkey FOREIGN KEY (provetype) REFERENCES grunnundersokelser.provetakingtype(identifier)
);
CREATE INDEX stempelprove_geotekniskborehullunders_fk_idx ON grunnundersokelser.stempelprove USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.trykksondering definition

-- Drop table

-- DROP TABLE grunnundersokelser.trykksondering;

CREATE TABLE grunnundersokelser.trykksondering (
	lokalid text NOT NULL,
	objtype text DEFAULT 'Trykksondering'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	insituteststarttidspunkt timestamptz NULL,
	insitutestslutttidspunkt timestamptz NULL,
	alpha float8 NULL,
	cptkorreksjonsfaktor float8 NULL,
	filtertype text NULL,
	initiellspissmotstand float8 NULL,
	metningsmedium text NULL,
	nedpressingskapasitet text NULL,
	nedpressningshastighet float8 NULL,
	nullpunktskorreksjon float8 NULL,
	rorkappekorreksjonsfaktor float8 NULL,
	sidefriksjonkorreksjon float8 NULL,
	sondeidentifikasjon text NULL,
	sondekalibreringdato timestamptz NULL,
	sondekvalitetklasse text NULL,
	spisskorreksjonfaktor float8 NULL,
	spisstype text NULL,
	atmosferisktrykkkorreksjon float8 NULL,
	hylseradiekorreksjon float8 NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT trykksondering_pkey PRIMARY KEY (lokalid),
	CONSTRAINT trykksondering_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT trykksondering_nedpressingskapasitet_fkey FOREIGN KEY (nedpressingskapasitet) REFERENCES grunnundersokelser.nedpressingskapasitet(identifier),
	CONSTRAINT trykksondering_sondekvalitetklasse_fkey FOREIGN KEY (sondekvalitetklasse) REFERENCES grunnundersokelser.sondekvalitetsklasse(identifier)
);
CREATE INDEX trykksondering_geotekniskborehullunders_fk_idx ON grunnundersokelser.trykksondering USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.trykksonderingdata definition

-- Drop table

-- DROP TABLE grunnundersokelser.trykksonderingdata;

CREATE TABLE grunnundersokelser.trykksonderingdata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'TrykksonderingData'::text NULL,
	anvendtlast float8 NULL,
	boretdybde float8 NULL,
	boretlengde float8 NOT NULL,
	friksjon float8 NULL,
	helning float8 NULL,
	initieltporetrykk float8 NULL,
	resistivitet float8 NULL,
	korrigertfriksjon float8 NULL,
	korrigertnedpressningskraft float8 NULL,
	nedpressinghastighet float8 NULL,
	nedpressingskraft float8 NULL,
	nedpressingstid int4 NULL,
	observasjonkode text NULL,
	observasjonmerknad text NULL,
	poretrykk float8 NULL,
	skjerbolgehastighet float8 NULL,
	temperatur float8 NULL,
	nedpressingtrykk float8 NULL,
	trykksondering_fk text NULL,
	CONSTRAINT trykksonderingdata_pkey PRIMARY KEY (objid),
	CONSTRAINT trykksonderingdata_trykksondering_fk_fkey FOREIGN KEY (trykksondering_fk) REFERENCES grunnundersokelser.trykksondering(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX trykksonderingdata_trykksondering_fk_idx ON grunnundersokelser.trykksonderingdata USING btree (trykksondering_fk);


-- grunnundersokelser.undersomr_underspkt definition

-- Drop table

-- DROP TABLE grunnundersokelser.undersomr_underspkt;

CREATE TABLE grunnundersokelser.undersomr_underspkt (
	undersomr_fk text NOT NULL,
	underspkt_fk text NOT NULL,
	CONSTRAINT undersomr_underspkt_pkey PRIMARY KEY (undersomr_fk, underspkt_fk),
	CONSTRAINT undersomr_underspkt_undersomr_fk_fkey FOREIGN KEY (undersomr_fk) REFERENCES grunnundersokelser.geotekniskunders(lokalid),
	CONSTRAINT undersomr_underspkt_underspkt_fk_fkey FOREIGN KEY (underspkt_fk) REFERENCES grunnundersokelser.geotekniskborehull(lokalid)
);
CREATE INDEX undersomr_underspkt_undersomr_fk_idx ON grunnundersokelser.undersomr_underspkt USING btree (undersomr_fk);
CREATE INDEX undersomr_underspkt_underspkt_fk_idx ON grunnundersokelser.undersomr_underspkt USING btree (underspkt_fk);


-- grunnundersokelser.vannprove definition

-- Drop table

-- DROP TABLE grunnundersokelser.vannprove;

CREATE TABLE grunnundersokelser.vannprove (
	lokalid text NOT NULL,
	objtype text DEFAULT 'VannPrøve'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	provetype text NULL,
	densitetprovetaking float8 NULL,
	miljotekniskundersokelse text NULL,
	vannprovetype text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT vannprove_pkey PRIMARY KEY (lokalid),
	CONSTRAINT vannprove_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT vannprove_provetype_fkey FOREIGN KEY (provetype) REFERENCES grunnundersokelser.provetakingtype(identifier),
	CONSTRAINT vannprove_vannprovetype_fkey FOREIGN KEY (vannprovetype) REFERENCES grunnundersokelser.vannprovekilde(identifier)
);
CREATE INDEX vannprove_geotekniskborehullunders_fk_idx ON grunnundersokelser.vannprove USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.vingeboring definition

-- Drop table

-- DROP TABLE grunnundersokelser.vingeboring;

CREATE TABLE grunnundersokelser.vingeboring (
	lokalid text NOT NULL,
	objtype text DEFAULT 'Vingeboring'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	insituteststarttidspunkt timestamptz NULL,
	insitutestslutttidspunkt timestamptz NULL,
	vannstandiborehull float8 NULL,
	vingediameter float8 NULL,
	vingehoyde float8 NULL,
	vingeidentitet text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT vingeboring_pkey PRIMARY KEY (lokalid),
	CONSTRAINT vingeboring_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid)
);
CREATE INDEX vingeboring_geotekniskborehullunders_fk_idx ON grunnundersokelser.vingeboring USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.vingeboringdata definition

-- Drop table

-- DROP TABLE grunnundersokelser.vingeboringdata;

CREATE TABLE grunnundersokelser.vingeboringdata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'VingeboringData'::text NULL,
	boretdybde float8 NULL,
	effektivdensitet float8 NULL,
	korrigertskjerfasthet float8 NULL,
	observasjonkode text NULL,
	observasjonmerknad text NULL,
	omrortskjerfasthet float8 NULL,
	omrorttorsjonmoment float8 NULL,
	sensitivitet float8 NULL,
	uomrortskjerfasthet float8 NULL,
	uomrorttorsjonmoment float8 NULL,
	boretlengde float8 NOT NULL,
	plastisitetindeks float8 NULL,
	vingeboring_fk text NULL,
	CONSTRAINT vingeboringdata_pkey PRIMARY KEY (objid),
	CONSTRAINT vingeboringdata_vingeboring_fk_fkey FOREIGN KEY (vingeboring_fk) REFERENCES grunnundersokelser.vingeboring(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX vingeboringdata_vingeboring_fk_idx ON grunnundersokelser.vingeboringdata USING btree (vingeboring_fk);


-- grunnundersokelser.blokkprove definition

-- Drop table

-- DROP TABLE grunnundersokelser.blokkprove;

CREATE TABLE grunnundersokelser.blokkprove (
	lokalid text NOT NULL,
	objtype text DEFAULT 'BlokkPrøve'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	provetype text NULL,
	densitetprovetaking float8 NULL,
	miljotekniskundersokelse text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT blokkprove_pkey PRIMARY KEY (lokalid),
	CONSTRAINT blokkprove_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT blokkprove_provetype_fkey FOREIGN KEY (provetype) REFERENCES grunnundersokelser.provetakingtype(identifier)
);
CREATE INDEX blokkprove_geotekniskborehullunders_fk_idx ON grunnundersokelser.blokkprove USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.deformasjonmaling definition

-- Drop table

-- DROP TABLE grunnundersokelser.deformasjonmaling;

CREATE TABLE grunnundersokelser.deformasjonmaling (
	lokalid text NOT NULL,
	objtype text DEFAULT 'DeformasjonMåling'::text NULL,
	datafangstdato timestamptz NULL,
	digitaliseringsmalestokk int4 NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	malemetode text NULL,
	malemetodehoyde text NULL,
	noyaktighet int4 NULL,
	noyaktighethoyde int4 NULL,
	oppdateringsdato timestamptz NULL,
	posisjon public.geometry(geometry, 25833) NOT NULL,
	observasjonstart timestamptz NULL,
	observasjonslutt timestamptz NULL,
	observator text NULL,
	opphav text NULL,
	borebeskrivelse text NULL,
	boretazimuth float8 NULL,
	borethelningsgrad float8 NULL,
	boretlengde float8 NULL,
	borlengdekvalitet text NULL,
	borlengdetilberg float8 NULL,
	dybdefragittposisjon float8 NULL,
	dybdefravannoverflaten float8 NULL,
	lenketiltileggsinfo text NULL,
	verforholdvedboring text NULL,
	hoyde float8 NULL,
	hoydereferanse text NULL,
	undersokelsenr text NULL,
	eksternid text NULL,
	eksternnavnerom text NULL,
	eksternversjonid text NULL,
	eksternleveringdato timestamptz NULL,
	opprettetdato timestamptz NOT NULL,
	dybdegrunnvannstand float8 NULL,
	forboretdiameter float8 NULL,
	forboretlengde float8 NULL,
	forboringmetode text NULL,
	stoppkode text NULL,
	forboretstartlengde float8 NULL,
	absoluttverdi bool NULL,
	installasjontidspunkt timestamptz NULL,
	installasjonniva float8 NULL,
	malertype text NULL,
	malepunkt float8 NULL,
	tilhorergb_fk text NULL,
	CONSTRAINT deformasjonmaling_pkey PRIMARY KEY (lokalid),
	CONSTRAINT enforce_dims_posisjon CHECK ((st_ndims(posisjon) = 2)),
	CONSTRAINT enforce_srid_posisjon CHECK ((st_srid(posisjon) = 25833)),
	CONSTRAINT deformasjonmaling_borlengdekvalitet_fkey FOREIGN KEY (borlengdekvalitet) REFERENCES grunnundersokelser.kvalitetborlengdetilberg(identifier),
	CONSTRAINT deformasjonmaling_hoydereferanse_fkey FOREIGN KEY (hoydereferanse) REFERENCES grunnundersokelser.nadag_hoyderef(identifier),
	CONSTRAINT deformasjonmaling_malemetode_fkey FOREIGN KEY (malemetode) REFERENCES grunnundersokelser.malemetode(identifier),
	CONSTRAINT deformasjonmaling_malemetodehoyde_fkey FOREIGN KEY (malemetodehoyde) REFERENCES grunnundersokelser.malemetodehoyde(identifier),
	CONSTRAINT deformasjonmaling_stoppkode_fkey FOREIGN KEY (stoppkode) REFERENCES grunnundersokelser.geotekniskstoppkode(identifier),
	CONSTRAINT deformasjonmaling_tilhorergb_fk_fkey FOREIGN KEY (tilhorergb_fk) REFERENCES grunnundersokelser.geotekniskborehull(lokalid)
);
CREATE INDEX deformasjonmaling_tilhorergb_fk_idx ON grunnundersokelser.deformasjonmaling USING btree (tilhorergb_fk);


-- grunnundersokelser.deformasjonovervakningdata definition

-- Drop table

-- DROP TABLE grunnundersokelser.deformasjonovervakningdata;

CREATE TABLE grunnundersokelser.deformasjonovervakningdata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'DeformasjonOvervåkningData'::text NULL,
	nedrealarmniva float8 NULL,
	ovrealarmniva float8 NULL,
	maledato date NULL,
	maletidspunkt timestamptz NULL,
	observasjonmerknad text NULL,
	akvifer text NULL,
	tilhorerdeformasjonmaling_fk text NULL,
	CONSTRAINT deformasjonovervakningdata_pkey PRIMARY KEY (objid),
	CONSTRAINT deformasjonovervakningdata_akvifer_fkey FOREIGN KEY (akvifer) REFERENCES grunnundersokelser.akvifertype(identifier),
	CONSTRAINT deformasjonovervakningdata_tilhorerdeformasjonmaling_fk_fkey FOREIGN KEY (tilhorerdeformasjonmaling_fk) REFERENCES grunnundersokelser.deformasjonmaling(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX deformasjonovervakningdata_tilhorerdeformasjonmaling_fk_idx ON grunnundersokelser.deformasjonovervakningdata USING btree (tilhorerdeformasjonmaling_fk);


-- grunnundersokelser.dilatometertest definition

-- Drop table

-- DROP TABLE grunnundersokelser.dilatometertest;

CREATE TABLE grunnundersokelser.dilatometertest (
	lokalid text NOT NULL,
	objtype text DEFAULT 'DilatometerTest'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	insituteststarttidspunkt timestamptz NULL,
	insitutestslutttidspunkt timestamptz NULL,
	materialindeks float8 NULL,
	horisontalspenningindeks float8 NULL,
	dilatometermodulus float8 NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT dilatometertest_pkey PRIMARY KEY (lokalid),
	CONSTRAINT dilatometertest_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid)
);
CREATE INDEX dilatometertest_geotekniskborehullunders_fk_idx ON grunnundersokelser.dilatometertest USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.dilatometertestdata definition

-- Drop table

-- DROP TABLE grunnundersokelser.dilatometertestdata;

CREATE TABLE grunnundersokelser.dilatometertestdata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'DilatometerTestData'::text NULL,
	boretdybde float8 NULL,
	observasjonmerknad text NULL,
	observasjonkode text NULL,
	kontakttrykkp0 float8 NULL,
	ekspansjontrykkp1 float8 NULL,
	horisontalkraft float8 NULL,
	poretrykk float8 NULL,
	dilatometertest_fk text NULL,
	CONSTRAINT dilatometertestdata_pkey PRIMARY KEY (objid),
	CONSTRAINT dilatometertestdata_dilatometertest_fk_fkey FOREIGN KEY (dilatometertest_fk) REFERENCES grunnundersokelser.dilatometertest(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX dilatometertestdata_dilatometertest_fk_idx ON grunnundersokelser.dilatometertestdata USING btree (dilatometertest_fk);


-- grunnundersokelser.dissipasjondata definition

-- Drop table

-- DROP TABLE grunnundersokelser.dissipasjondata;

CREATE TABLE grunnundersokelser.dissipasjondata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'DissipasjonData'::text NULL,
	boretdybde float8 NULL,
	dissipasjonsporetrykku1 float8 NULL,
	dissipasjonsporetrykku2 float8 NULL,
	dissipasjonsporetrykku3 float8 NULL,
	dissipasjonstidspunkt timestamptz NULL,
	friksjon float8 NULL,
	observasjonkode text NULL,
	observasjonmerknad text NULL,
	poretrykk1 float8 NULL,
	poretrykk2 float8 NULL,
	poretrykk3 float8 NULL,
	spissmotstand float8 NULL,
	trykksondering_fk text NULL,
	CONSTRAINT dissipasjondata_pkey PRIMARY KEY (objid),
	CONSTRAINT dissipasjondata_trykksondering_fk_fkey FOREIGN KEY (trykksondering_fk) REFERENCES grunnundersokelser.trykksondering(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX dissipasjondata_trykksondering_fk_idx ON grunnundersokelser.dissipasjondata USING btree (trykksondering_fk);


-- grunnundersokelser.dynamisksondering definition

-- Drop table

-- DROP TABLE grunnundersokelser.dynamisksondering;

CREATE TABLE grunnundersokelser.dynamisksondering (
	lokalid text NOT NULL,
	objtype text DEFAULT 'DynamiskSondering'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	torvtykkelse float8 NULL,
	antproveuttakforstyrretmatr int4 NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT dynamisksondering_pkey PRIMARY KEY (lokalid),
	CONSTRAINT dynamisksondering_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid)
);
CREATE INDEX dynamisksondering_geotekniskborehullunders_fk_idx ON grunnundersokelser.dynamisksondering USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.dynamisksonderingdata definition

-- Drop table

-- DROP TABLE grunnundersokelser.dynamisksonderingdata;

CREATE TABLE grunnundersokelser.dynamisksonderingdata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'DynamiskSonderingData'::text NULL,
	boretlengde float8 NOT NULL,
	dreiemoment float8 NULL,
	fallhoyde float8 NULL,
	harrotasjon bool NULL,
	nedpressingtid int4 NULL,
	observasjonkode text NULL,
	observasjonmerknad text NULL,
	proveuttaknummer text NULL,
	rammotstand float8 NULL,
	rotasjonhastighet float8 NULL,
	slagfrekvens float8 NULL,
	dynamisksondering_fk text NULL,
	CONSTRAINT dynamisksonderingdata_pkey PRIMARY KEY (objid),
	CONSTRAINT dynamisksonderingdata_dynamisksondering_fk_fkey FOREIGN KEY (dynamisksondering_fk) REFERENCES grunnundersokelser.dynamisksondering(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX dynamisksonderingdata_dynamisksondering_fk_idx ON grunnundersokelser.dynamisksonderingdata USING btree (dynamisksondering_fk);


-- grunnundersokelser.gassmaling definition

-- Drop table

-- DROP TABLE grunnundersokelser.gassmaling;

CREATE TABLE grunnundersokelser.gassmaling (
	lokalid text NOT NULL,
	objtype text DEFAULT 'GassMåling'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	insituteststarttidspunkt timestamptz NULL,
	insitutestslutttidspunkt timestamptz NULL,
	plassering text NULL,
	byggnummer text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT gassmaling_pkey PRIMARY KEY (lokalid),
	CONSTRAINT gassmaling_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid)
);
CREATE INDEX gassmaling_geotekniskborehullunders_fk_idx ON grunnundersokelser.gassmaling USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.gassprove definition

-- Drop table

-- DROP TABLE grunnundersokelser.gassprove;

CREATE TABLE grunnundersokelser.gassprove (
	lokalid text NOT NULL,
	objtype text DEFAULT 'GassPrøve'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	fraborlengde float8 NULL,
	tilborlengde float8 NULL,
	provetype text NULL,
	densitetprovetaking float8 NULL,
	miljotekniskundersokelse text NULL,
	geotekniskborehullunders_fk text NULL,
	CONSTRAINT gassprove_pkey PRIMARY KEY (lokalid),
	CONSTRAINT gassprove_geotekniskborehullunders_fk_fkey FOREIGN KEY (geotekniskborehullunders_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT gassprove_provetype_fkey FOREIGN KEY (provetype) REFERENCES grunnundersokelser.provetakingtype(identifier)
);
CREATE INDEX gassprove_geotekniskborehullunders_fk_idx ON grunnundersokelser.gassprove USING btree (geotekniskborehullunders_fk);


-- grunnundersokelser.geotekniskfeltunders definition

-- Drop table

-- DROP TABLE grunnundersokelser.geotekniskfeltunders;

CREATE TABLE grunnundersokelser.geotekniskfeltunders (
	lokalid text NOT NULL,
	objtype text DEFAULT 'GeotekniskFeltUnders'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	posisjon public.geometry(geometry, 25833) NOT NULL,
	geotekniskfeltundersmetode text NULL,
	eksternid text NULL,
	eksternnavnerom text NULL,
	eksternversjonid text NULL,
	eksternleveringdato timestamptz NULL,
	opprettetdato timestamptz NULL,
	feltunderstype text NULL,
	tolkningmetode text NULL,
	hoydefjell float8 NULL,
	hoyde float8 NULL,
	hoydereferanse text NULL,
	feltundersnr text NULL,
	tilhorergu_fk text NULL,
	CONSTRAINT enforce_dims_posisjon CHECK ((st_ndims(posisjon) = 2)),
	CONSTRAINT enforce_srid_posisjon CHECK ((st_srid(posisjon) = 25833)),
	CONSTRAINT geotekniskfeltunders_pkey PRIMARY KEY (lokalid),
	CONSTRAINT geotekniskfeltunders_feltunderstype_fkey FOREIGN KEY (feltunderstype) REFERENCES grunnundersokelser.feltunderstypekode(identifier),
	CONSTRAINT geotekniskfeltunders_geotekniskfeltundersmetode_fkey FOREIGN KEY (geotekniskfeltundersmetode) REFERENCES grunnundersokelser.geotekniskfeltundersmetodekode(identifier),
	CONSTRAINT geotekniskfeltunders_hoydereferanse_fkey FOREIGN KEY (hoydereferanse) REFERENCES grunnundersokelser.nadag_hoyderef(identifier),
	CONSTRAINT geotekniskfeltunders_tilhorergu_fk_fkey FOREIGN KEY (tilhorergu_fk) REFERENCES grunnundersokelser.geotekniskunders(lokalid),
	CONSTRAINT geotekniskfeltunders_tolkningmetode_fkey FOREIGN KEY (tolkningmetode) REFERENCES grunnundersokelser.tolkningmetodekode(identifier)
);
CREATE INDEX geotekniskfeltunders_tilhorergu_fk_idx ON grunnundersokelser.geotekniskfeltunders USING btree (tilhorergu_fk);


-- grunnundersokelser.geoteknisktolketpunkt definition

-- Drop table

-- DROP TABLE grunnundersokelser.geoteknisktolketpunkt;

CREATE TABLE grunnundersokelser.geoteknisktolketpunkt (
	lokalid text NOT NULL,
	objtype text DEFAULT 'GeotekniskTolketPunkt'::text NULL,
	navnerom text NOT NULL,
	versjonid text NULL,
	tolketav text NULL,
	tolkettidspunkt timestamptz NULL,
	navn text NULL,
	posisjon public.geometry(geometry, 25833) NOT NULL,
	hoyde float8 NULL,
	hoydereferanse text NOT NULL,
	digitaliseringsmalestokk int4 NULL,
	malemetode text NULL,
	malemetodehoyde text NULL,
	noyaktighet int4 NULL,
	noyaktighethoyde int4 NULL,
	oppdateringsdato timestamptz NULL,
	beskrivelse text NULL,
	tilhorergu_fk text NULL,
	tilhorergb_fk text NULL,
	CONSTRAINT enforce_dims_posisjon CHECK ((st_ndims(posisjon) = 2)),
	CONSTRAINT enforce_srid_posisjon CHECK ((st_srid(posisjon) = 25833)),
	CONSTRAINT geoteknisktolketpunkt_pkey PRIMARY KEY (lokalid),
	CONSTRAINT geoteknisktolketpunkt_hoydereferanse_fkey FOREIGN KEY (hoydereferanse) REFERENCES grunnundersokelser.nadag_hoyderef(identifier),
	CONSTRAINT geoteknisktolketpunkt_malemetode_fkey FOREIGN KEY (malemetode) REFERENCES grunnundersokelser.malemetode(identifier),
	CONSTRAINT geoteknisktolketpunkt_malemetodehoyde_fkey FOREIGN KEY (malemetodehoyde) REFERENCES grunnundersokelser.malemetodehoyde(identifier),
	CONSTRAINT geoteknisktolketpunkt_tilhorergb_fk_fkey FOREIGN KEY (tilhorergb_fk) REFERENCES grunnundersokelser.geotekniskborehull(lokalid),
	CONSTRAINT geoteknisktolketpunkt_tilhorergu_fk_fkey FOREIGN KEY (tilhorergu_fk) REFERENCES grunnundersokelser.geotekniskunders(lokalid)
);
CREATE INDEX geoteknisktolketpunkt_tilhorergb_fk_idx ON grunnundersokelser.geoteknisktolketpunkt USING btree (tilhorergb_fk);
CREATE INDEX geoteknisktolketpunkt_tilhorergu_fk_idx ON grunnundersokelser.geoteknisktolketpunkt USING btree (tilhorergu_fk);


-- grunnundersokelser.grunnvanndata definition

-- Drop table

-- DROP TABLE grunnundersokelser.grunnvanndata;

CREATE TABLE grunnundersokelser.grunnvanndata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'GrunnvannData'::text NULL,
	maledato date NULL,
	dybdegrunnvannstand float8 NULL,
	maletidspunkt timestamptz NULL,
	observasjonkode text NULL,
	observasjonmerknad text NULL,
	ph float8 NULL,
	ledningsevne float8 NULL,
	oksygeninnhold float8 NULL,
	temperatur float8 NULL,
	redoks float8 NULL,
	turbiditet float8 NULL,
	boretlengde float8 NULL,
	grunnvannobservasjonkode text NULL,
	ergyldig bool NULL,
	grunnvannmaling_fk text NULL,
	CONSTRAINT grunnvanndata_pkey PRIMARY KEY (objid),
	CONSTRAINT grunnvanndata_grunnvannmaling_fk_fkey FOREIGN KEY (grunnvannmaling_fk) REFERENCES grunnundersokelser.grunnvannmaling(lokalid) ON DELETE CASCADE ON UPDATE CASCADE,
	CONSTRAINT grunnvanndata_grunnvannobservasjonkode_fkey FOREIGN KEY (grunnvannobservasjonkode) REFERENCES grunnundersokelser.geotekniskgrunnvannobservasjonkode(identifier)
);
CREATE INDEX grunnvanndata_grunnvannmaling_fk_idx ON grunnundersokelser.grunnvanndata USING btree (grunnvannmaling_fk);


-- grunnundersokelser.hydrauliskedata definition

-- Drop table

-- DROP TABLE grunnundersokelser.hydrauliskedata;

CREATE TABLE grunnundersokelser.hydrauliskedata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'HydrauliskeData'::text NULL,
	maledato date NULL,
	maletidspunkt timestamptz NULL,
	observasjonmerknad text NULL,
	hydrauliskkonduktivitet text NULL,
	dybdegrunnvannstand float8 NULL,
	hydraulisktest_fk text NULL,
	CONSTRAINT hydrauliskedata_pkey PRIMARY KEY (objid),
	CONSTRAINT hydrauliskedata_hydrauliskkonduktivitet_fkey FOREIGN KEY (hydrauliskkonduktivitet) REFERENCES grunnundersokelser.hydrauliskkonduktivitet(identifier),
	CONSTRAINT hydrauliskedata_hydraulisktest_fk_fkey FOREIGN KEY (hydraulisktest_fk) REFERENCES grunnundersokelser.hydraulisktest(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX hydrauliskedata_hydraulisktest_fk_idx ON grunnundersokelser.hydrauliskedata USING btree (hydraulisktest_fk);


-- grunnundersokelser.poretrykkdata definition

-- Drop table

-- DROP TABLE grunnundersokelser.poretrykkdata;

CREATE TABLE grunnundersokelser.poretrykkdata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'PoretrykkData'::text NULL,
	avlesing0kontroll float8 NULL,
	avlesingetter0kontroll float8 NULL,
	avlesingfor0kontroll float8 NULL,
	avstandmanometerfilterspiss float8 NULL,
	avstandtoppslangetilvannstand float8 NULL,
	barometertrykk float8 NULL,
	dybdegrunnvannstand float8 NULL,
	maledato date NULL,
	maletidspunkt timestamptz NULL,
	observasjonkode text NULL,
	observasjonmerknad text NULL,
	poretrykk float8 NULL,
	trykkhoyde float8 NULL,
	poretrykkmaling_fk text NULL,
	CONSTRAINT poretrykkdata_pkey PRIMARY KEY (objid),
	CONSTRAINT poretrykkdata_poretrykkmaling_fk_fkey FOREIGN KEY (poretrykkmaling_fk) REFERENCES grunnundersokelser.poretrykkmaling(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX poretrykkdata_poretrykkmaling_fk_idx ON grunnundersokelser.poretrykkdata USING btree (poretrykkmaling_fk);


-- grunnundersokelser.poretrykkdatainsitu definition

-- Drop table

-- DROP TABLE grunnundersokelser.poretrykkdatainsitu;

CREATE TABLE grunnundersokelser.poretrykkdatainsitu (
	objid int4 NOT NULL,
	objtype text DEFAULT 'PoretrykkDataInsitu'::text NULL,
	boretdybde float8 NULL,
	enhetsvekt float8 NULL,
	observasjonkode text NULL,
	observasjonmerknad text NULL,
	poretrykk float8 NULL,
	boretlengde float8 NOT NULL,
	tyngde float8 NULL,
	trykksondering_fk text NULL,
	CONSTRAINT poretrykkdatainsitu_pkey PRIMARY KEY (objid),
	CONSTRAINT poretrykkdatainsitu_trykksondering_fk_fkey FOREIGN KEY (trykksondering_fk) REFERENCES grunnundersokelser.trykksondering(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX poretrykkdatainsitu_trykksondering_fk_idx ON grunnundersokelser.poretrykkdatainsitu USING btree (trykksondering_fk);


-- grunnundersokelser.deformasjonmaledata definition

-- Drop table

-- DROP TABLE grunnundersokelser.deformasjonmaledata;

CREATE TABLE grunnundersokelser.deformasjonmaledata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'DeformasjonMåleData'::text NULL,
	maledato date NULL,
	maletidspunkt timestamptz NULL,
	deformasjonobservasjonkode text NULL,
	observasjonmerknad text NULL,
	setning float8 NULL,
	deformasjonx float8 NULL,
	deformasjony float8 NULL,
	deformasjonz float8 NULL,
	ergyldig bool NULL,
	boretlengde float8 NULL,
	observasjonkode text NULL,
	tilhorerdeformasjonmaling_fk text NULL,
	CONSTRAINT deformasjonmaledata_pkey PRIMARY KEY (objid),
	CONSTRAINT deformasjonmaledata_deformasjonobservasjonkode_fkey FOREIGN KEY (deformasjonobservasjonkode) REFERENCES grunnundersokelser.deformasjonobservasjonkode(identifier),
	CONSTRAINT deformasjonmaledata_tilhorerdeformasjonmaling_fk_fkey FOREIGN KEY (tilhorerdeformasjonmaling_fk) REFERENCES grunnundersokelser.deformasjonmaling(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX deformasjonmaledata_tilhorerdeformasjonmaling_fk_idx ON grunnundersokelser.deformasjonmaledata USING btree (tilhorerdeformasjonmaling_fk);


-- grunnundersokelser.gassdata definition

-- Drop table

-- DROP TABLE grunnundersokelser.gassdata;

CREATE TABLE grunnundersokelser.gassdata (
	objid int4 NOT NULL,
	objtype text DEFAULT 'GassData'::text NULL,
	ch4 float8 NULL,
	hg float8 NULL,
	gassmaling_fk text NULL,
	CONSTRAINT gassdata_pkey PRIMARY KEY (objid),
	CONSTRAINT gassdata_gassmaling_fk_fkey FOREIGN KEY (gassmaling_fk) REFERENCES grunnundersokelser.gassmaling(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX gassdata_gassmaling_fk_idx ON grunnundersokelser.gassdata USING btree (gassmaling_fk);


-- grunnundersokelser.geotekniskdokument definition

-- Drop table

-- DROP TABLE grunnundersokelser.geotekniskdokument;

CREATE TABLE grunnundersokelser.geotekniskdokument (
	objid int4 NOT NULL,
	objtype text DEFAULT 'GeotekniskDokument'::text NULL,
	dokumentid text NULL,
	dokumentnokkel text NULL,
	dokumenttype text NOT NULL,
	dokumentfilnavn text NULL,
	dokumenturl text NULL,
	innholdtype text NULL,
	beskrivelse text NULL,
	eksternid text NULL,
	eksternnavnerom text NULL,
	eksternversjonid text NULL,
	eksternleveringdato timestamptz NULL,
	dokumentnavn text NULL,
	opprettetdato timestamptz NULL,
	dokumentnr text NULL,
	dokumentdato timestamptz NULL,
	tilhorerfeltunders_fk text NULL,
	tilhorergu_fk text NULL,
	tilhorergb_fk text NULL,
	tilhorergbu_fk text NULL,
	CONSTRAINT geotekniskdokument_pkey PRIMARY KEY (objid),
	CONSTRAINT geotekniskdokument_dokumenttype_fkey FOREIGN KEY (dokumenttype) REFERENCES grunnundersokelser.nadag_dokumenttype(identifier),
	CONSTRAINT geotekniskdokument_tilhorerfeltunders_fk_fkey FOREIGN KEY (tilhorerfeltunders_fk) REFERENCES grunnundersokelser.geotekniskfeltunders(lokalid),
	CONSTRAINT geotekniskdokument_tilhorergb_fk_fkey FOREIGN KEY (tilhorergb_fk) REFERENCES grunnundersokelser.geotekniskborehull(lokalid),
	CONSTRAINT geotekniskdokument_tilhorergbu_fk_fkey FOREIGN KEY (tilhorergbu_fk) REFERENCES grunnundersokelser.geotekniskborehullunders(lokalid),
	CONSTRAINT geotekniskdokument_tilhorergu_fk_fkey FOREIGN KEY (tilhorergu_fk) REFERENCES grunnundersokelser.geotekniskunders(lokalid)
);
CREATE INDEX geotekniskdokument_dokumentid_idx ON grunnundersokelser.geotekniskdokument USING btree (dokumentid);
CREATE INDEX geotekniskdokument_tilhorerfeltunders_fk_idx ON grunnundersokelser.geotekniskdokument USING btree (tilhorerfeltunders_fk);
CREATE INDEX geotekniskdokument_tilhorergb_fk_idx ON grunnundersokelser.geotekniskdokument USING btree (tilhorergb_fk);
CREATE INDEX geotekniskdokument_tilhorergbu_fk_idx ON grunnundersokelser.geotekniskdokument USING btree (tilhorergbu_fk);
CREATE INDEX geotekniskdokument_tilhorergu_fk_idx ON grunnundersokelser.geotekniskdokument USING btree (tilhorergu_fk);


-- grunnundersokelser.geoteknisktolketlag definition

-- Drop table

-- DROP TABLE grunnundersokelser.geoteknisktolketlag;

CREATE TABLE grunnundersokelser.geoteknisktolketlag (
	objid int4 NOT NULL,
	objtype text DEFAULT 'GeotekniskTolketLag'::text NULL,
	tolketlagid text NULL,
	klassifiseringmetode text NULL,
	hovedlagklassifiseringskode text NULL,
	lagbeskrivelse text NULL,
	tolketav text NULL,
	tolkettidspunkt timestamptz NULL,
	tolkningmerknad text NULL,
	navn text NULL,
	paterrengoverflate bool NULL,
	vurdering float8 NULL,
	underterrengoverflate bool NULL,
	eksternid text NULL,
	eksternnavnerom text NULL,
	eksternversjonid text NULL,
	eksternleveringdato timestamptz NULL,
	posisjon public.geometry(geometry, 25833) NOT NULL,
	hoyde float8 NULL,
	hoydereferanse text NULL,
	tilhorertolketpunkt_fk text NULL,
	CONSTRAINT enforce_dims_posisjon CHECK ((st_ndims(posisjon) = 2)),
	CONSTRAINT enforce_srid_posisjon CHECK ((st_srid(posisjon) = 25833)),
	CONSTRAINT geoteknisktolketlag_pkey PRIMARY KEY (objid),
	CONSTRAINT geoteknisktolketlag_hovedlagklassifiseringskode_fkey FOREIGN KEY (hovedlagklassifiseringskode) REFERENCES grunnundersokelser.hovedlagklassifisering(identifier),
	CONSTRAINT geoteknisktolketlag_hoydereferanse_fkey FOREIGN KEY (hoydereferanse) REFERENCES grunnundersokelser.nadag_hoyderef(identifier),
	CONSTRAINT geoteknisktolketlag_klassifiseringmetode_fkey FOREIGN KEY (klassifiseringmetode) REFERENCES grunnundersokelser.klassifiseringsmetode(identifier),
	CONSTRAINT geoteknisktolketlag_tilhorertolketpunkt_fk_fkey FOREIGN KEY (tilhorertolketpunkt_fk) REFERENCES grunnundersokelser.geoteknisktolketpunkt(lokalid) ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX geoteknisktolketlag_tilhorertolketpunkt_fk_idx ON grunnundersokelser.geoteknisktolketlag USING btree (tilhorertolketpunkt_fk);
CREATE INDEX geoteknisktolketlag_tolketlagid_idx ON grunnundersokelser.geoteknisktolketlag USING btree (tolketlagid);


-- grunnundersokelser.geotekniskborehullunders_borehullforlop source

CREATE OR REPLACE VIEW grunnundersokelser.geotekniskborehullunders_borehullforlop
AS SELECT geotekniskborehullunders.lokalid,
    geotekniskborehullunders.borehullforlop
   FROM grunnundersokelser.geotekniskborehullunders;


-- grunnundersokelser.geotekniskborehullunders_posisjon source

CREATE OR REPLACE VIEW grunnundersokelser.geotekniskborehullunders_posisjon
AS SELECT geotekniskborehullunders.lokalid,
    geotekniskborehullunders.objtype,
    geotekniskborehullunders.datafangstdato,
    geotekniskborehullunders.digitaliseringsmalestokk,
    geotekniskborehullunders.navnerom,
    geotekniskborehullunders.versjonid,
    geotekniskborehullunders.malemetode,
    geotekniskborehullunders.malemetodehoyde,
    geotekniskborehullunders.noyaktighet,
    geotekniskborehullunders.noyaktighethoyde,
    geotekniskborehullunders.oppdateringsdato,
    geotekniskborehullunders.posisjon,
    geotekniskborehullunders.borebeskrivelse,
    geotekniskborehullunders.boretazimuth,
    geotekniskborehullunders.borethelningsgrad,
    geotekniskborehullunders.boretlengde,
    geotekniskborehullunders.borlengdekvalitet,
    geotekniskborehullunders.borlengdetilberg,
    geotekniskborehullunders.dybdefragittposisjon,
    geotekniskborehullunders.dybdefravannoverflaten,
    geotekniskborehullunders.lenketiltileggsinfo,
    geotekniskborehullunders.opphav,
    geotekniskborehullunders.undersokelseslutt,
    geotekniskborehullunders.undersokelsestart,
    geotekniskborehullunders.verforholdvedboring,
    geotekniskborehullunders.hoyde,
    geotekniskborehullunders.hoydereferanse,
    geotekniskborehullunders.undersokelsenr,
    geotekniskborehullunders.eksternid,
    geotekniskborehullunders.eksternnavnerom,
    geotekniskborehullunders.eksternversjonid,
    geotekniskborehullunders.eksternleveringdato,
    geotekniskborehullunders.opprettetdato,
    geotekniskborehullunders.geotekniskmetode,
    geotekniskborehullunders.dybdegrunnvannstand,
    geotekniskborehullunders.forboretdiameter,
    geotekniskborehullunders.forboretlengde,
    geotekniskborehullunders.forboringmetode,
    geotekniskborehullunders.stoppkode,
    geotekniskborehullunders.forboretstartlengde,
    geotekniskborehullunders.underspkt_fk
   FROM grunnundersokelser.geotekniskborehullunders;