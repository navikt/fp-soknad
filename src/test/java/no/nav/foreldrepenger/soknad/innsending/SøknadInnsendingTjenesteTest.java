package no.nav.foreldrepenger.soknad.innsending;

import static no.nav.foreldrepenger.kontrakter.felles.kodeverk.KontoType.FEDREKVOTE;
import static no.nav.foreldrepenger.kontrakter.felles.kodeverk.KontoType.FELLESPERIODE;
import static no.nav.foreldrepenger.kontrakter.felles.kodeverk.KontoType.FORELDREPENGER_FØR_FØDSEL;
import static no.nav.foreldrepenger.kontrakter.felles.kodeverk.KontoType.MØDREKVOTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import jakarta.persistence.EntityManager;
import no.nav.foreldrepenger.kontrakter.felles.kodeverk.KontoType;
import no.nav.foreldrepenger.kontrakter.felles.typer.Fødselsnummer;
import no.nav.foreldrepenger.kontrakter.felles.typer.Orgnummer;
import no.nav.foreldrepenger.kontrakter.felles.typer.Saksnummer;
import no.nav.foreldrepenger.soknad.database.JpaExtension;
import no.nav.foreldrepenger.soknad.innsending.fordel.ProsessTaskGruppeUtleder;
import no.nav.foreldrepenger.soknad.innsending.fordel.dokument.ArkivFilType;
import no.nav.foreldrepenger.soknad.innsending.fordel.dokument.DokumentEntitet;
import no.nav.foreldrepenger.soknad.innsending.fordel.dokument.DokumentRepository;
import no.nav.foreldrepenger.soknad.innsending.fordel.dokument.ForsendelseStatus;
import no.nav.foreldrepenger.soknad.innsending.fordel.utils.SøknadJsonMapper;
import no.nav.foreldrepenger.soknad.innsending.validering.UttaksperioderValideringException;
import no.nav.foreldrepenger.soknad.kontrakt.BrukerRolle;
import no.nav.foreldrepenger.soknad.kontrakt.ForeldrepengesøknadDto;
import no.nav.foreldrepenger.soknad.kontrakt.SøkerDto;
import no.nav.foreldrepenger.soknad.kontrakt.UtenlandsoppholdsperiodeDto;
import no.nav.foreldrepenger.soknad.kontrakt.barn.FødselDto;
import no.nav.foreldrepenger.soknad.kontrakt.barn.TerminDto;
import no.nav.foreldrepenger.soknad.kontrakt.builder.AnnenforelderBuilder;
import no.nav.foreldrepenger.soknad.kontrakt.builder.EndringssøknadBuilder;
import no.nav.foreldrepenger.soknad.kontrakt.builder.EngangsstønadBuilder;
import no.nav.foreldrepenger.soknad.kontrakt.builder.ForeldrepengerBuilder;
import no.nav.foreldrepenger.soknad.kontrakt.builder.OpptjeningMaler;
import no.nav.foreldrepenger.soknad.kontrakt.builder.SvangerskapspengerBuilder;
import no.nav.foreldrepenger.soknad.kontrakt.ettersendelse.BrukerTekstDto;
import no.nav.foreldrepenger.soknad.kontrakt.ettersendelse.EttersendelseDto;
import no.nav.foreldrepenger.soknad.kontrakt.ettersendelse.YtelseType;
import no.nav.foreldrepenger.soknad.kontrakt.foreldrepenger.Dekningsgrad;
import no.nav.foreldrepenger.soknad.kontrakt.foreldrepenger.uttaksplan.FellesUttaksplanDto.OverføringÅrsak;
import no.nav.foreldrepenger.soknad.kontrakt.foreldrepenger.uttaksplan.FellesUttaksplanDto.Rolle;
import no.nav.foreldrepenger.soknad.kontrakt.foreldrepenger.uttaksplan.FellesUttaksplanDto.UttakDto;
import no.nav.foreldrepenger.soknad.kontrakt.foreldrepenger.uttaksplan.FellesUttaksplanDto.UttakPeriodeDto;
import no.nav.foreldrepenger.soknad.kontrakt.svangerskapspenger.ArbeidsforholdDto;
import no.nav.foreldrepenger.soknad.kontrakt.svangerskapspenger.TilretteleggingbehovDto;
import no.nav.foreldrepenger.soknad.kontrakt.vedlegg.DokumentTypeId;
import no.nav.foreldrepenger.soknad.kontrakt.vedlegg.Dokumenterer;
import no.nav.foreldrepenger.soknad.kontrakt.vedlegg.InnsendingType;
import no.nav.foreldrepenger.soknad.kontrakt.vedlegg.VedleggDto;
import no.nav.foreldrepenger.soknad.mellomlagring.MellomlagringTjeneste;
import no.nav.foreldrepenger.soknad.utils.InnloggetBruker;
import no.nav.vedtak.felles.prosesstask.api.ProsessTaskData;
import no.nav.vedtak.felles.prosesstask.api.ProsessTaskTjeneste;

@ExtendWith(MockitoExtension.class)
@ExtendWith(JpaExtension.class)
class SøknadInnsendingTjenesteTest {

    @Mock
    private MellomlagringTjeneste mellomlagringTjeneste;
    @Mock
    private InnloggetBruker innloggetBruker;
    @Mock
    private ProsessTaskTjeneste prosessTaskTjeneste;

    private DokumentRepository dokumentRepository;
    private SøknadInnsendingTjeneste søknadInnsendingTjeneste;

    @BeforeEach
    void setUp(EntityManager entityManager) {
        dokumentRepository = new DokumentRepository(entityManager);
        var ptGruppeUtleder = new ProsessTaskGruppeUtleder(Base64.getEncoder().encodeToString("HMAC_SECRET".getBytes()));
        søknadInnsendingTjeneste = new SøknadInnsendingTjeneste(mellomlagringTjeneste, innloggetBruker, dokumentRepository, prosessTaskTjeneste,
            ptGruppeUtleder);
    }

    @Test
    void foreldepengesoknad_med_vedlegg_innsending_tjeneste_seralisering_roundtrip_test() {
        // Arrange
        var familehendelseDato = LocalDateTime.now().minusWeeks(1).toLocalDate();
        var fnr = new Fødselsnummer("1234567890");
        var søknad = (ForeldrepengesøknadDto) new ForeldrepengerBuilder()
            .medRolle(BrukerRolle.MOR)
            .medSøkerinfo(new SøkerDto(fnr, new SøkerDto.Navn("Per", null, null), null))
            .medBarn(new TerminDto(2, LocalDate.now().minusMonths(1), LocalDate.now().minusMonths(1).plusWeeks(2)))
            .medUttaksplan(List.of(
                uttak(FORELDREPENGER_FØR_FØDSEL, familehendelseDato.minusWeeks(3), familehendelseDato.minusDays(1)),
                uttak(MØDREKVOTE, familehendelseDato, familehendelseDato.plusWeeks(15).minusDays(1)),
                uttak(FELLESPERIODE, familehendelseDato.plusWeeks(15), familehendelseDato.plusWeeks(31).minusDays(1))))
            .medDekningsgrad(Dekningsgrad.HUNDRE)
            .medUtenlandsopphold(List.of())
            .medAnnenForelder(AnnenforelderBuilder.norskMedRettighetNorge(new Fødselsnummer("0987654321")).build())
            .medVedlegg(List.of(new VedleggDto(UUID.randomUUID(), DokumentTypeId.I000141, InnsendingType.LASTET_OPP, null,
                new Dokumenterer(Dokumenterer.DokumentererType.BARN, null, null))))
            .build();
        when(innloggetBruker.brukerFraKontekst()).thenReturn(fnr.value());
        var pdfByteArray = new byte[]{1, 2, 3};
        when(mellomlagringTjeneste.lesKryptertVedlegg(any(), any())).thenReturn(Optional.of(pdfByteArray));

        // Act
        søknadInnsendingTjeneste.lagreSøknadInnsending(søknad);

        // Assert
        var forsendelser = dokumentRepository.hentForsendelse(fnr.value());
        assertThat(forsendelser).hasSize(1);
        var forsendelse = forsendelser.getFirst();
        assertThat(forsendelse.getStatus()).isEqualTo(ForsendelseStatus.PENDING);
        assertThat(forsendelse.getForsendelseMottatt()).isBeforeOrEqualTo(LocalDateTime.now());
        assertThat(forsendelse.getSaksnummer()).isEmpty();
        assertThat(forsendelse.getJournalpostId()).isEmpty();

        var dokumenter = dokumentRepository.hentDokumenter(forsendelse.getForsendelseId());
        assertThat(dokumenter).hasSize(2);
        assertThat(dokumenter).extracting(DokumentEntitet::getArkivFilType).containsExactlyInAnyOrder(ArkivFilType.JSON, ArkivFilType.PDFA);
        assertThat(dokumenter).extracting(DokumentEntitet::getDokumentTypeId).containsExactlyInAnyOrder(DokumentTypeId.I000005, DokumentTypeId.I000141);

        var søknadDokument = dokumenter.stream().filter(DokumentEntitet::erSøknad).findFirst().orElseThrow();
        assertThat(søknadDokument.getArkivFilType()).isEqualTo(ArkivFilType.JSON);
        assertThat(søknadDokument.getDokumentTypeId()).isEqualTo(DokumentTypeId.I000005); // FP fødsel
        var søknadDeseralisert = SøknadJsonMapper.deseraliserSøknad(søknadDokument);
        assertThat(søknadDeseralisert).isEqualTo(søknad);

        var vedleggDokument = dokumenter.stream().filter(dokumentEntitet -> !dokumentEntitet.erSøknad()).findFirst().orElseThrow();
        assertThat(vedleggDokument.getArkivFilType()).isEqualTo(ArkivFilType.PDFA);
        assertThat(vedleggDokument.getDokumentTypeId()).isEqualTo(DokumentTypeId.I000141);
        assertThat(vedleggDokument.getByteArrayDokument()).isEqualTo(pdfByteArray);
    }

    @Test
    void engangsstønad_utenlandsopphold_innsending_tjeneste_seralisering_roundtrip_test() {
        // Arrange
        var fnr = new Fødselsnummer("1234567890");
        var søknad = new EngangsstønadBuilder()
            .medSøkerinfo(new SøkerDto(fnr, new SøkerDto.Navn("Per", null, "Pål"), null))
            .medBarn(new FødselDto(2, LocalDate.now().minusMonths(1), LocalDate.now().minusMonths(1).plusWeeks(2)))
            .medUtenlandsopphold(List.of(new UtenlandsoppholdsperiodeDto(LocalDate.now().minusYears(1), LocalDate.now().minusMonths(6), "XXK")))
            .build();
        when(innloggetBruker.brukerFraKontekst()).thenReturn(fnr.value());

        // Act
        søknadInnsendingTjeneste.lagreSøknadInnsending(søknad);

        // Assert
        var forsendelser = dokumentRepository.hentForsendelse(fnr.value());
        assertThat(forsendelser).hasSize(1);
        var forsendelse = forsendelser.getFirst();
        assertThat(forsendelse.getStatus()).isEqualTo(ForsendelseStatus.PENDING);
        assertThat(forsendelse.getForsendelseMottatt()).isBeforeOrEqualTo(LocalDateTime.now());
        assertThat(forsendelse.getSaksnummer()).isEmpty();
        assertThat(forsendelse.getJournalpostId()).isEmpty();

        var dokumenter = dokumentRepository.hentDokumenter(forsendelse.getForsendelseId());
        assertThat(dokumenter).hasSize(1);
        var søknadDokument = dokumenter.getFirst();
        assertThat(søknadDokument.getArkivFilType()).isEqualTo(ArkivFilType.JSON);
        assertThat(søknadDokument.getDokumentTypeId()).isEqualTo(DokumentTypeId.I000003); // ES fødsel
        var søknadDeseralisert = SøknadJsonMapper.deseraliserSøknad(søknadDokument);
        assertThat(søknadDeseralisert).isEqualTo(søknad); // Roundtrip test
    }

    @Test
    void svp_innsending_tjeneste_seralisering_roundtrip_test() {
        // Arrange
        var fnr = new Fødselsnummer("1234567890");
        var tilrettelegginger = List.of(
            new TilretteleggingbehovDto(new ArbeidsforholdDto.VirksomhetDto(new Orgnummer("987654321")), LocalDate.now().minusMonths(2), null, null,
                List.of(
                    new TilretteleggingbehovDto.TilretteleggingDto.Hel(LocalDate.now().minusMonths(2)),
                    new TilretteleggingbehovDto.TilretteleggingDto.Del(LocalDate.now().minusMonths(1), 44.3),
                    new TilretteleggingbehovDto.TilretteleggingDto.Ingen(LocalDate.now().minusWeeks(2))
                ))
        );
        var søknad = new SvangerskapspengerBuilder(tilrettelegginger)
            .medSøkerinfo(new SøkerDto(fnr, new SøkerDto.Navn("Per", null, null), null))
            .medBarn(new TerminDto(1, LocalDate.now().minusMonths(1), LocalDate.now().minusMonths(1).plusWeeks(2)))
            .medUtenlandsopphold(List.of(new UtenlandsoppholdsperiodeDto(LocalDate.now().minusYears(1), LocalDate.now().minusMonths(6), "XXK")))
            .medFrilansInformasjon(OpptjeningMaler.frilansOpptjening())
            .medSelvstendigNæringsdrivendeInformasjon(OpptjeningMaler.egenNaeringOpptjening("123456789"))
            .build();
        when(innloggetBruker.brukerFraKontekst()).thenReturn(fnr.value());

        // Act
        søknadInnsendingTjeneste.lagreSøknadInnsending(søknad);

        // Assert
        var forsendelser = dokumentRepository.hentForsendelse(fnr.value());
        assertThat(forsendelser).hasSize(1);
        var forsendelse = forsendelser.getFirst();
        assertThat(forsendelse.getStatus()).isEqualTo(ForsendelseStatus.PENDING);
        assertThat(forsendelse.getForsendelseMottatt()).isBeforeOrEqualTo(LocalDateTime.now());
        assertThat(forsendelse.getSaksnummer()).isEmpty();
        assertThat(forsendelse.getJournalpostId()).isEmpty();

        var dokumenter = dokumentRepository.hentDokumenter(forsendelse.getForsendelseId());
        assertThat(dokumenter).hasSize(1);
        var søknadDokument = dokumenter.getFirst();
        assertThat(søknadDokument.getArkivFilType()).isEqualTo(ArkivFilType.JSON);
        assertThat(søknadDokument.getDokumentTypeId()).isEqualTo(DokumentTypeId.I000001); // ES fødsel
        var søknadDeseralisert = SøknadJsonMapper.deseraliserSøknad(søknadDokument);
        assertThat(søknadDeseralisert).isEqualTo(søknad); // Roundtrip test
    }

    @Test
    void endringssøknad_foreldrepenger_innsending_tjeneste_seralisering_roundtrip_test() {
        // Arrange
        var familehendelseDato = LocalDateTime.now().minusWeeks(1).toLocalDate();
        var fnr = new Fødselsnummer("1234567890");
        var søknad = new EndringssøknadBuilder(new Saksnummer("9292929"))
            .medRolle(BrukerRolle.MOR)
            .medSøkerinfo(new SøkerDto(fnr, new SøkerDto.Navn("Per", null, null), null))
            .medBarn(new TerminDto(2, LocalDate.now().minusMonths(1), LocalDate.now().minusMonths(1).plusWeeks(2)))
            .medUttaksplan(List.of(
                uttak(FORELDREPENGER_FØR_FØDSEL, familehendelseDato.minusWeeks(3), familehendelseDato.minusDays(1)),
                uttak(MØDREKVOTE, familehendelseDato, familehendelseDato.plusWeeks(15).minusDays(1)),
                uttak(FELLESPERIODE, familehendelseDato.plusWeeks(15), familehendelseDato.plusWeeks(31).minusDays(1))))
            .medEndringsdato(familehendelseDato.minusWeeks(3).with(DayOfWeek.MONDAY))
            .medAnnenForelder(AnnenforelderBuilder.norskMedRettighetNorge(new Fødselsnummer("0987654321")).build())
            .build();
        when(innloggetBruker.brukerFraKontekst()).thenReturn(fnr.value());

        // Act
        søknadInnsendingTjeneste.lagreSøknadInnsending(søknad);

        // Assert
        var forsendelser = dokumentRepository.hentForsendelse(fnr.value());
        assertThat(forsendelser).hasSize(1);
        var forsendelse = forsendelser.getFirst();
        assertThat(forsendelse.getStatus()).isEqualTo(ForsendelseStatus.PENDING);
        assertThat(forsendelse.getForsendelseMottatt()).isBeforeOrEqualTo(LocalDateTime.now());
        assertThat(forsendelse.getSaksnummer()).hasValue(søknad.saksnummer().value());
        assertThat(forsendelse.getJournalpostId()).isEmpty();

        var dokumenter = dokumentRepository.hentDokumenter(forsendelse.getForsendelseId());
        assertThat(dokumenter).hasSize(1);
        var søknadDokument = dokumenter.getFirst();
        assertThat(søknadDokument.getArkivFilType()).isEqualTo(ArkivFilType.JSON);
        assertThat(søknadDokument.getDokumentTypeId()).isEqualTo(DokumentTypeId.I000050); // FP Endring
        var søknadDeseralisert = SøknadJsonMapper.deseraliserSøknad(søknadDokument);
        assertThat(søknadDeseralisert).isEqualTo(søknad); // Roundtrip test
    }

    @Test
    void ettersendelse_lagres_ned_på_riktig_format() {
        // Arrange
        var ettersendelse = new EttersendelseDto(
            null,
            new Saksnummer("99999"),
            new Fødselsnummer("11111111"),
            YtelseType.FORELDREPENGER,
            null,
            List.of(
                new VedleggDto(UUID.randomUUID(), DokumentTypeId.I000141, InnsendingType.LASTET_OPP, null, null),
                new VedleggDto(UUID.randomUUID(), DokumentTypeId.I000038, InnsendingType.LASTET_OPP, null, null)
            )
        );
        when(innloggetBruker.brukerFraKontekst()).thenReturn(ettersendelse.fnr().value());
        when(mellomlagringTjeneste.lesKryptertVedlegg(any(), any())).thenReturn(Optional.of(new byte[]{1, 2, 3}));

        // Act
        søknadInnsendingTjeneste.lagreEttersendelseInnsending(ettersendelse);

        // Assert
        var forsendelser = dokumentRepository.hentForsendelse(ettersendelse.fnr().value());
        assertThat(forsendelser).hasSize(1);
        var forsendelse = forsendelser.getFirst();
        assertThat(forsendelse.getStatus()).isEqualTo(ForsendelseStatus.PENDING);
        assertThat(forsendelse.getForsendelseMottatt()).isBeforeOrEqualTo(LocalDateTime.now());
        assertThat(forsendelse.getSaksnummer()).hasValue(ettersendelse.saksnummer().value());
        assertThat(forsendelse.getJournalpostId()).isEmpty();

        var dokumenter = dokumentRepository.hentDokumenter(forsendelse.getForsendelseId());
        assertThat(dokumenter).hasSize(2);
        assertThat(dokumenter).extracting(DokumentEntitet::getArkivFilType).containsExactlyInAnyOrder(ArkivFilType.PDFA, ArkivFilType.PDFA);
        assertThat(dokumenter).extracting(DokumentEntitet::getDokumentTypeId).containsExactlyInAnyOrder(DokumentTypeId.I000141, DokumentTypeId.I000038);
        assertThat(dokumenter).extracting(DokumentEntitet::getByteArrayDokument).containsExactlyInAnyOrder(new byte[]{1, 2, 3}, new byte[]{1, 2, 3});
    }

    @Test
    void uttalese_om_tilbakebetaling_test() {
        // Arrange
        var ettersendelse = new EttersendelseDto(
            null,
            new Saksnummer("99999"),
            new Fødselsnummer("11111111"),
            YtelseType.FORELDREPENGER,
            new BrukerTekstDto(DokumentTypeId.I000119, "Dette er en uttalelse om tilbakebetaling"),
            null
        );
        when(innloggetBruker.brukerFraKontekst()).thenReturn(ettersendelse.fnr().value());

        // Act
        søknadInnsendingTjeneste.lagreEttersendelseInnsending(ettersendelse);

        // Assert
        var forsendelser = dokumentRepository.hentForsendelse(ettersendelse.fnr().value());
        assertThat(forsendelser).hasSize(1);
        var forsendelse = forsendelser.getFirst();
        assertThat(forsendelse.getStatus()).isEqualTo(ForsendelseStatus.PENDING);
        assertThat(forsendelse.getForsendelseMottatt()).isBeforeOrEqualTo(LocalDateTime.now());
        assertThat(forsendelse.getSaksnummer()).hasValue(ettersendelse.saksnummer().value());
        assertThat(forsendelse.getJournalpostId()).isEmpty();

        var dokumenter = dokumentRepository.hentDokumenter(forsendelse.getForsendelseId());
        assertThat(dokumenter).hasSize(1);
        var uttalelseDokument = dokumenter.getFirst();
        assertThat(uttalelseDokument.getDokumentTypeId()).isEqualTo(ettersendelse.brukerTekst().dokumentType());
        assertThat(uttalelseDokument.getArkivFilType()).isEqualTo(ArkivFilType.JSON);
        var deseralisertUttalelse = SøknadJsonMapper.deseraliserUttalelsePåTilbakebetaling(uttalelseDokument);
        assertThat(deseralisertUttalelse).isEqualTo(new UtalelseOmTilbakebetaling(ettersendelse.type(), ettersendelse.brukerTekst()));
    }

    @Test
    void uttalese_om_tilbakebetaling_med_vedlegg_test() {
        // Arrange
        var ettersendelse = new EttersendelseDto(
            null,
            new Saksnummer("99999"),
            new Fødselsnummer("11111111"),
            YtelseType.FORELDREPENGER,
            new BrukerTekstDto(DokumentTypeId.I000119, "Dette er en uttalelse om tilbakebetaling"),
            List.of(
                new VedleggDto(UUID.randomUUID(), DokumentTypeId.I000119, InnsendingType.LASTET_OPP, null, null),
                new VedleggDto(UUID.randomUUID(), DokumentTypeId.I000119, InnsendingType.LASTET_OPP, null, null)
            )
        );
        when(innloggetBruker.brukerFraKontekst()).thenReturn(ettersendelse.fnr().value());
        when(mellomlagringTjeneste.lesKryptertVedlegg(any(), any())).thenReturn(Optional.of(new byte[]{1, 2, 3}));

        // Act
        søknadInnsendingTjeneste.lagreEttersendelseInnsending(ettersendelse);

        // Assert
        var forsendelser = dokumentRepository.hentForsendelse(ettersendelse.fnr().value());
        assertThat(forsendelser).hasSize(1);
        var forsendelse = forsendelser.getFirst();
        assertThat(forsendelse.getStatus()).isEqualTo(ForsendelseStatus.PENDING);
        assertThat(forsendelse.getForsendelseMottatt()).isBeforeOrEqualTo(LocalDateTime.now());
        assertThat(forsendelse.getSaksnummer()).hasValue(ettersendelse.saksnummer().value());
        assertThat(forsendelse.getJournalpostId()).isEmpty();

        var dokumenter = dokumentRepository.hentDokumenter(forsendelse.getForsendelseId());
        assertThat(dokumenter).hasSize(3);
        assertThat(dokumenter).extracting(DokumentEntitet::getArkivFilType).containsExactlyInAnyOrder(ArkivFilType.JSON, ArkivFilType.PDFA, ArkivFilType.PDFA);
        assertThat(dokumenter).extracting(DokumentEntitet::getDokumentTypeId).containsExactlyInAnyOrder(DokumentTypeId.I000119, DokumentTypeId.I000119,  DokumentTypeId.I000119);

        var uttalelseDokument = dokumenter.stream().filter(DokumentEntitet::erUttalelseOmTilbakebetaling).findFirst().orElseThrow();
        assertThat(uttalelseDokument.getDokumentTypeId()).isEqualTo(ettersendelse.brukerTekst().dokumentType());
        assertThat(uttalelseDokument.getArkivFilType()).isEqualTo(ArkivFilType.JSON);
        var deseralisertUttalelse = SøknadJsonMapper.deseraliserUttalelsePåTilbakebetaling(uttalelseDokument);
        assertThat(deseralisertUttalelse).isEqualTo(new UtalelseOmTilbakebetaling(ettersendelse.type(), ettersendelse.brukerTekst()));
    }

    @Test
    void hvis_søknad_innehiolder_duplikate_vedlegg_skal_vi_hive_exception() {
        // Arrange
        var familehendelseDato = LocalDateTime.now().minusWeeks(1).toLocalDate();
        var fnr = new Fødselsnummer("1234567890");
        var vedlegg1 = new VedleggDto(UUID.randomUUID(), DokumentTypeId.I000141, InnsendingType.LASTET_OPP, null, new Dokumenterer(Dokumenterer.DokumentererType.BARN, null, null));
        var søknad = (ForeldrepengesøknadDto) new ForeldrepengerBuilder()
            .medRolle(BrukerRolle.MOR)
            .medSøkerinfo(new SøkerDto(fnr, new SøkerDto.Navn("Per", null, null), null))
            .medBarn(new TerminDto(2, LocalDate.now().minusMonths(1), LocalDate.now().minusMonths(1).plusWeeks(2)))
            .medUttaksplan(List.of(
                uttak(FORELDREPENGER_FØR_FØDSEL, familehendelseDato.minusWeeks(3), familehendelseDato.minusDays(1)),
                uttak(MØDREKVOTE, familehendelseDato, familehendelseDato.plusWeeks(15).minusDays(1)),
                uttak(FELLESPERIODE, familehendelseDato.plusWeeks(15), familehendelseDato.plusWeeks(31).minusDays(1))))
            .medDekningsgrad(Dekningsgrad.HUNDRE)
            .medUtenlandsopphold(List.of())
            .medAnnenForelder(AnnenforelderBuilder.norskMedRettighetNorge(new Fødselsnummer("0987654321")).build())
            .medVedlegg(List.of(vedlegg1, vedlegg1)) // Duplikat vedlegg
            .build();
        when(innloggetBruker.brukerFraKontekst()).thenReturn(fnr.value());

        // Act/Assert
        assertThatThrownBy(() -> søknadInnsendingTjeneste.lagreSøknadInnsending(søknad))
            .isInstanceOf(DuplikateVedleggException.class);
    }

    @Test
    void foreldrepengesøknad_med_ugyldig_uttaksperiode_tom_før_fom_skal_kaste_exception() {
        // Arrange
        var fom = LocalDate.now();
        var tom = fom.minusDays(1);
        var fnr = new Fødselsnummer("1234567890");
        var søknad = (ForeldrepengesøknadDto) new ForeldrepengerBuilder()
            .medRolle(BrukerRolle.MOR)
            .medSøkerinfo(new SøkerDto(fnr, new SøkerDto.Navn("Per", null, null), null))
            .medBarn(new TerminDto(2, LocalDate.now().minusMonths(1), LocalDate.now().minusMonths(1).plusWeeks(2)))
            .medUttaksplan(List.of(uttak(MØDREKVOTE, fom, tom)))
            .medDekningsgrad(Dekningsgrad.HUNDRE)
            .medUtenlandsopphold(List.of())
            .medAnnenForelder(AnnenforelderBuilder.norskMedRettighetNorge(new Fødselsnummer("0987654321")).build())
            .build();

        // Act/Assert
        assertThatThrownBy(() -> søknadInnsendingTjeneste.lagreSøknadInnsending(søknad))
            .isInstanceOf(UttaksperioderValideringException.class)
            .hasMessageContaining("tom er før fom");

        assertThat(dokumentRepository.hentForsendelse(fnr.value())).isEmpty();
    }

    @Test
    void foreldrepengesøknad_med_overlappende_uttaksperiode_skal_kaste_exception() {
        // Arrange
        var now = LocalDate.now();

        var uttaksplan = List.of(uttak(MØDREKVOTE, now, now), uttak(MØDREKVOTE, now, now.plusDays(3)));

        var søknad = (ForeldrepengesøknadDto) new ForeldrepengerBuilder().medRolle(BrukerRolle.MOR).medUttaksplan(uttaksplan).build();

        // Act/Assert
        assertThatThrownBy(() -> søknadInnsendingTjeneste.lagreSøknadInnsending(søknad))
            .isInstanceOf(UttaksperioderValideringException.class)
            .hasMessageContaining("Uttaksplan inneholder overlappende perioder");
    }

    @Test
    void foreldrepengesøknad_med_overlapp_omsluttende_periode_skal_kaste_exception() {
        // Arrange
        var now = LocalDate.now();
        var uttaksplan = List.of(
            uttak(MØDREKVOTE, now, now.plusDays(10)),
            new UttakPeriodeDto(now.plusDays(2), now.plusDays(2),
                new UttakDto(Rolle.MOR, FEDREKVOTE, null, OverføringÅrsak.SYKDOM_ANNEN_FORELDER, null, null, null, false, null), null, null)
        );
        var søknad = (ForeldrepengesøknadDto) new ForeldrepengerBuilder().medRolle(BrukerRolle.MOR).medUttaksplan(uttaksplan).build();

        // Act/Assert
        assertThatThrownBy(() -> søknadInnsendingTjeneste.lagreSøknadInnsending(søknad))
            .isInstanceOf(UttaksperioderValideringException.class)
            .hasMessageContaining("Uttaksplan inneholder overlappende perioder");
    }

    @Test
    void endringssøknad_med_ugyldig_uttaksperiode_tom_før_fom_skal_kaste_exception() {
        // Arrange
        var fom = LocalDate.now();
        var tom = fom.minusDays(1);
        var fnr = new Fødselsnummer("1234567890");
        var søknad = new EndringssøknadBuilder(new Saksnummer("9292929"))
            .medRolle(BrukerRolle.MOR)
            .medSøkerinfo(new SøkerDto(fnr, new SøkerDto.Navn("Per", null, null), null))
            .medBarn(new TerminDto(2, LocalDate.now().minusMonths(1), LocalDate.now().minusMonths(1).plusWeeks(2)))
            .medUttaksplan(List.of(uttak(MØDREKVOTE, fom, tom)))
            .medEndringsdato(fom.with(DayOfWeek.MONDAY))
            .medAnnenForelder(AnnenforelderBuilder.norskMedRettighetNorge(new Fødselsnummer("0987654321")).build())
            .build();

        // Act/Assert
        assertThatThrownBy(() -> søknadInnsendingTjeneste.lagreSøknadInnsending(søknad))
            .isInstanceOf(UttaksperioderValideringException.class)
            .hasMessageContaining("tom er før fom");

        assertThat(dokumentRepository.hentForsendelse(fnr.value())).isEmpty();
    }

    @Test
    void foreldrepengesøknad_med_tom_uttaksplan_skal_kaste_exception() {
        // Arrange
        var fnr = new Fødselsnummer("1234567890");
        var søknad = (ForeldrepengesøknadDto) new ForeldrepengerBuilder()
            .medRolle(BrukerRolle.MOR)
            .medSøkerinfo(new SøkerDto(fnr, new SøkerDto.Navn("Per", null, null), null))
            .medBarn(new TerminDto(2, LocalDate.now().minusMonths(1), LocalDate.now().minusMonths(1).plusWeeks(2)))
            .medUttaksplan(List.of())
            .medDekningsgrad(Dekningsgrad.HUNDRE)
            .medUtenlandsopphold(List.of())
            .medAnnenForelder(AnnenforelderBuilder.norskMedRettighetNorge(new Fødselsnummer("0987654321")).build())
            .build();

        // Act/Assert
        assertThatThrownBy(() -> søknadInnsendingTjeneste.lagreSøknadInnsending(søknad))
            .isInstanceOf(UttaksperioderValideringException.class)
            .hasMessageContaining("minst én periode");

        assertThat(dokumentRepository.hentForsendelse(fnr.value())).isEmpty();
    }

    @Test
    void endringssøknad_med_tom_uttaksplan_skal_kaste_exception() {
        // Arrange
        var fnr = new Fødselsnummer("1234567890");
        var søknad = new EndringssøknadBuilder(new Saksnummer("9292929"))
            .medRolle(BrukerRolle.MOR)
            .medSøkerinfo(new SøkerDto(fnr, new SøkerDto.Navn("Per", null, null), null))
            .medBarn(new TerminDto(2, LocalDate.now().minusMonths(1), LocalDate.now().minusMonths(1).plusWeeks(2)))
            .medUttaksplan(List.of())
            .medEndringsdato(LocalDate.now().with(DayOfWeek.MONDAY))
            .medAnnenForelder(AnnenforelderBuilder.norskMedRettighetNorge(new Fødselsnummer("0987654321")).build())
            .build();

        // Act/Assert
        assertThatThrownBy(() -> søknadInnsendingTjeneste.lagreSøknadInnsending(søknad))
            .isInstanceOf(UttaksperioderValideringException.class)
            .hasMessageContaining("minst én periode");

        assertThat(dokumentRepository.hentForsendelse(fnr.value())).isEmpty();
    }

    @Test
    void innsending_skal_sette_gruppe_og_sekvens() {
        // Arrange
        var nå = Instant.now().toEpochMilli();
        var fnr = new Fødselsnummer("1234567890");
        var søknad = new EngangsstønadBuilder()
            .medSøkerinfo(new SøkerDto(fnr, new SøkerDto.Navn("Per", null, "Pål"), null))
            .medBarn(new FødselDto(2, LocalDate.now().minusMonths(1), LocalDate.now().minusMonths(1).plusWeeks(2)))
            .medUtenlandsopphold(List.of(new UtenlandsoppholdsperiodeDto(LocalDate.now().minusYears(1), LocalDate.now().minusMonths(6), "XXK")))
            .build();
        when(innloggetBruker.brukerFraKontekst()).thenReturn(fnr.value());
        var taskDataCaptor = ArgumentCaptor.forClass(ProsessTaskData.class);

        // Act
        søknadInnsendingTjeneste.lagreSøknadInnsending(søknad);

        // Assert
        verify(prosessTaskTjeneste).lagre(taskDataCaptor.capture());
        assertThat(taskDataCaptor.getValue().getGruppe()).isEqualTo("bf05ae03af3662b1");
        assertThat(taskDataCaptor.getValue().getSekvens()).isGreaterThanOrEqualTo(nå);
        assertThat(taskDataCaptor.getValue().getSekvens()).isLessThanOrEqualTo(Instant.now().toEpochMilli());
    }

    private static UttakPeriodeDto uttak(KontoType konto, LocalDate fom, LocalDate tom) {
        return new UttakPeriodeDto(fom, tom, new UttakDto(Rolle.MOR, konto, null, null, null, null, null, false, null), null, null);
    }
}
