package no.nav.foreldrepenger.soknad.server.konfig;

import java.util.HashSet;
import java.util.Set;

import io.swagger.v3.rest.integration.resources.OpenApiResource;
import jakarta.ws.rs.ApplicationPath;
import jakarta.ws.rs.core.Application;
import no.nav.foreldrepenger.konfig.Environment;
import no.nav.foreldrepenger.soknad.innsending.SøknadRest;
import no.nav.foreldrepenger.soknad.mellomlagring.MellomlagringRest;
import no.nav.vedtak.openapi.OpenApiUtils;
import no.nav.vedtak.openapi.TypegenereringOpenApiReader;
import no.nav.vedtak.server.rest.AuthenticationFilter;
import no.nav.vedtak.server.rest.FpRestJacksonFeature;
import no.nav.vedtak.server.rest.RestSecureLogFeature;

@ApplicationPath(ApiConfig.API_URI)
public class ApiConfig extends Application {

    public static final String API_URI = "/api";
    private static final Environment ENV = Environment.current();

    public ApiConfig() {
        if (!ENV.isProd()) {
            registerOpenApi();
        }
    }

    @Override
    public Set<Class<?>> getClasses() {
        var classes = new HashSet<>(getApplicationClasses());
        classes.add(AuthenticationFilter.class);
        classes.add(FpRestJacksonFeature.class); // Jackson konfigurasjon
        classes.add(RestSecureLogFeature.class);  // Sørger for logging av feil (validering og annet) til sikkerlogg
        if (!ENV.isProd()) {
            classes.add(OpenApiResource.class);
        }
        return Set.copyOf(classes);
    }

    private static Set<Class<?>> getApplicationClasses() {
        return Set.of(SøknadRest.class, MellomlagringRest.class);
    }

    private void registerOpenApi() {
        var contextPath = ENV.getProperty("context.path", "/fpsoknad");
        OpenApiUtils.openApiConfigFor("Fpsoknad - specifikasjon for typegenerering frontend", contextPath, this)
            .readerClass(TypegenereringOpenApiReader.class)
            .registerClasses(getApplicationClasses())
            .buildOpenApiContext();
    }
}
