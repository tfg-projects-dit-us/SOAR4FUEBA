package us.dit.ueba.soar.services.wih;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import us.dit.ueba.soar.integrations.velociraptor.config.EvidenceTypes;
import us.dit.ueba.soar.integrations.velociraptor.vql.VqlInterface;

/**
 * {@link VelociraptorClient} delega en {@link VqlInterface}: aquí se simula, así que no hace falta servidor.
 */
@ExtendWith(MockitoExtension.class)
class VelociraptorClientTest {

    @Mock
    VqlInterface vqlService;

    @Mock
    EvidenceTypes evidenceTypes;

    @InjectMocks
    VelociraptorClient cliente;

    @Test
    void cambiaElNivelDelUsuarioEnTodosLosArtefactos() {
        when(evidenceTypes.getEvidences()).thenReturn(List.of("userlog", "userlogon"));

        cliente.changeLogLevel4User("CRITICAL", "alice");

        // En cada tabla se retira al usuario y se vuelve a añadir con el nivel nuevo
        InOrder orden = inOrder(vqlService);
        orden.verify(vqlService).deleteUser("userlog", "alice");
        orden.verify(vqlService).addUser("userlog", "alice", "CRITICAL");
        orden.verify(vqlService).deleteUser("userlogon", "alice");
        orden.verify(vqlService).addUser("userlogon", "alice", "CRITICAL");
        orden.verifyNoMoreInteractions();
    }

    @Test
    void sinArtefactosConfiguradosNoHaceNada() {
        when(evidenceTypes.getEvidences()).thenReturn(List.of());

        cliente.changeLogLevel4User("CRITICAL", "alice");

        verifyNoInteractions(vqlService);
    }

    @Test
    void elUsuarioEsObligatorio() {
        assertThrows(IllegalArgumentException.class, () -> cliente.changeLogLevel4User("CRITICAL", " "));
        verifyNoInteractions(vqlService);
    }
}
