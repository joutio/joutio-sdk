package com.joutio.axon.grpc.command;

import com.joutio.axon.grpc.GrpcEndpoint;
import com.joutio.axon.grpc.membership.LocalCapabilities;
import com.joutio.axon.grpc.membership.Topology;
import com.joutio.axon.grpc.membership.TopologyListener;
import org.axonframework.commandhandling.CommandMessage;
import org.axonframework.commandhandling.distributed.CommandMessageFilter;
import org.axonframework.commandhandling.distributed.CommandRouter;
import org.axonframework.commandhandling.distributed.ConsistentHash;
import org.axonframework.commandhandling.distributed.Member;
import org.axonframework.commandhandling.distributed.RoutingStrategy;
import org.axonframework.commandhandling.distributed.SimpleMember;
import org.axonframework.commandhandling.distributed.commandfilter.CommandNameFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;

/**
 * Anneau de routage des commandes : le {@link ConsistentHash} d'Axon, reconstruit à chaque changement de la
 * topologie gRPC.
 *
 * <p>Chaque émetteur (BFF, réplique, saga) calcule le pod d'un agrégat sur son propre anneau ; ces anneaux doivent
 * être identiques, sinon deux pods traitent le même agrégat. Ils le sont par construction : un membre y entre sous
 * le nom qu'il annonce lui-même ({@code clientId}), avec sa charge et ses commandes lues par {@code Capabilities}, et
 * la membership garde un pair illisible sur ses dernières capacités connues au lieu de l'exclure de son seul côté.</p>
 */
public class GrpcCommandRouter implements CommandRouter, TopologyListener {

    private static final Logger logger = LoggerFactory.getLogger(GrpcCommandRouter.class);

    private final RoutingStrategy routingStrategy;
    private final LocalCapabilities localCapabilities;
    private volatile ConsistentHash ring = new ConsistentHash();

    public GrpcCommandRouter(RoutingStrategy routingStrategy, LocalCapabilities localCapabilities) {
        this.routingStrategy = routingStrategy;
        this.localCapabilities = localCapabilities;
    }

    @Override
    public Optional<Member> findDestination(CommandMessage<?> command) {
        return ring.getMember(routingStrategy.getRoutingKey(command), command);
    }

    /**
     * Charge du pod, posée par le {@code DistributedCommandBus}. Ses commandes sont annoncées par le connecteur à
     * chaque abonnement : le filtre reçu ici n'apporte rien de plus.
     */
    @Override
    public void updateMembership(int loadFactor, CommandMessageFilter commandFilter) {
        localCapabilities.updateLoadFactor(loadFactor);
    }

    @Override
    public void onTopologyChanged(Topology topology) {
        ConsistentHash next = ringOf(topology);
        ConsistentHash previous = ring;
        ring = next;
        if (!next.getMembers().equals(previous.getMembers())) {
            logger.info("Command routing ring: {}", next.getMembers().stream().map(Member::name).sorted().toList());
        }
    }

    static ConsistentHash ringOf(Topology topology) {
        ConsistentHash hash = new ConsistentHash();
        for (com.joutio.axon.grpc.membership.Member member : topology.members()) {
            if (member.commandNames().isEmpty()) {
                continue;
            }
            Member destination = new SimpleMember<GrpcEndpoint>(member.clientId(), member.endpoint(), member.local(),
                    null);
            hash = hash.with(destination, member.loadFactor(), new CommandNameFilter(member.commandNames()));
        }
        return hash;
    }
}
