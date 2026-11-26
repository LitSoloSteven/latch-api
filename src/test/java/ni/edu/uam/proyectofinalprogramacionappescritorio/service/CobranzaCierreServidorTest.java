package ni.edu.uam.proyectofinalprogramacionappescritorio.service;

import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateTransactions;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateUtil;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Inquilino;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Propiedad;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Propietario;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Rol;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Unidad;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Usuario;
import ni.edu.uam.proyectofinalprogramacionappescritorio.util.PasswordHasher;
import ni.edu.uam.proyectofinalprogramacionappescritorio.util.RegistroTareaUnica;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pruebas de servidor para tareas exclusivas (H1/H2) y cancelación cooperativa de cobranza. */
class CobranzaCierreServidorTest {

    @Test
    void registroTareaUnicaImpideDobleEjecucionSimultaneaYRechazaDuranteCierre() {
        RegistroTareaUnica registro = new RegistroTareaUnica("H1-prueba");
        try (var primera = registro.iniciar("Lote 1")) {
            assertTrue(registro.hayActividad());
            assertThrows(IllegalStateException.class, () -> registro.iniciar("Lote 2"));
        }
        assertFalse(registro.hayActividad());

        registro.bloquearNuevas(true);
        try {
            assertThrows(IllegalStateException.class, () -> registro.iniciar("Lote 3"));
        } finally {
            registro.bloquearNuevas(false);
        }
    }

    @Test
    void h2RespetaCancelacionCooperativaEntreContratos() {
        Properties props = new Properties();
        props.setProperty("hibernate.connection.driver_class", "org.h2.Driver");
        props.setProperty("hibernate.connection.url", "jdbc:h2:mem:h2cancel_" + UUID.randomUUID() + ";MODE=PostgreSQL");
        props.setProperty("hibernate.connection.username", "sa");
        props.setProperty("hibernate.hbm2ddl.auto", "create-drop");

        try (SessionFactory factory = HibernateUtil.construir(props)) {
            HibernateTransactions tx = new HibernateTransactions(factory);
            tx.ejecutar(session -> {
                Usuario u = new Usuario("h2-prop", new PasswordHasher().crear("ClaveSintetica-2026".toCharArray()), Rol.PROPIETARIO);
                session.persist(u);
                session.flush();
                Propietario prop = new Propietario(u, "Prop H2", "h2@example.test", null);
                session.persist(prop);
                Propiedad p = new Propiedad();
                p.setNombre("Edificio H2");
                p.setDireccion("Dir H2");
                p.setPropietario(prop);
                session.persist(p);
                Inquilino inq = new Inquilino();
                inq.setNombre("Inq H2");
                inq.setIdentificacion("H2-" + UUID.randomUUID().toString().replace("-", ""));
                session.persist(inq);
                for (int i = 0; i < 3; i++) {
                    Unidad uni = new Unidad();
                    uni.setPropiedadId(p.getId());
                    uni.setCodigo("U-" + i);
                    uni.setCanonReferencia(new BigDecimal("100.00"));
                    uni.setMoneda("USD");
                    session.persist(uni);
                    session.flush();
                    session.createNativeMutationQuery("""
                            insert into contrato (id, unidad_id, inquilino_id, inicio, fin, canon, moneda,
                                                  dia_pago, deposito_pactado, estado, version)
                            values (:id, :uid, :iid, :ini, :fin, 100.00, 'USD', 5, 0, 'Vigente', 0)
                            """)
                            .setParameter("id", UUID.randomUUID())
                            .setParameter("uid", uni.getId())
                            .setParameter("iid", inq.getId())
                            .setParameter("ini", LocalDate.of(2026, 1, 1))
                            .setParameter("fin", LocalDate.of(2026, 11, 30))
                            .executeUpdate();
                }
                return null;
            });

            CobranzaService cobranza = new CobranzaService(tx);
            var res = cobranza.revisarMoraYVencimientosSistema(LocalDate.of(2026, 11, 25), () -> true);
            assertEquals(0, res.marcadosPorVencer());
            assertEquals(0, res.marcadosVencido());
        }
    }
}
