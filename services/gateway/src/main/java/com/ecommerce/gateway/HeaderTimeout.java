package com.ecommerce.gateway;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.LastHttpContent;
import java.time.Duration;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.reactor.netty.NettyReactiveWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.stereotype.Component;
import reactor.netty.NettyPipeline;

/**
 * Fecha a conexão cujo cabeçalho não chega inteiro no prazo. O idle-timeout não basta: um byte de vez em
 * quando o reinicia, e o Reactor Netty não tem outro limite antes de o cabeçalho terminar.
 */
@Component
class HeaderTimeout implements WebServerFactoryCustomizer<NettyReactiveWebServerFactory> {

    private final Duration timeout;

    HeaderTimeout(@Value("${gateway.header-timeout}") Duration timeout) {
        this.timeout = timeout;
    }

    @Override
    public void customize(NettyReactiveWebServerFactory factory) {
        factory.addServerCustomizers(server -> server.doOnChannelInit((observer, channel, address) ->
                // Aqui passam os pedidos já decodificados e as respostas antes de virarem bytes.
                channel.pipeline().addBefore(NettyPipeline.HttpTrafficHandler, "headerTimeout", new Deadline())));
    }

    /** Um por conexão. O prazo só corre quando não há pedido em atendimento. */
    private final class Deadline extends ChannelDuplexHandler {

        private int unanswered;
        private Future<?> pending;

        @Override
        public void channelActive(ChannelHandlerContext context) {
            start(context);
            context.fireChannelActive();
        }

        @Override
        public void channelRead(ChannelHandlerContext context, Object message) {
            if (message instanceof HttpRequest) {
                unanswered++;
                stop();
            }
            context.fireChannelRead(message);
        }

        @Override
        public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
            // O "100 Continue" também é uma resposta completa, mas o pedido continua aberto.
            boolean interim = message instanceof HttpResponse response
                    && response.status().equals(HttpResponseStatus.CONTINUE);
            if (message instanceof LastHttpContent && !interim && --unanswered == 0) {
                start(context);
            }
            context.write(message, promise);
        }

        @Override
        public void channelInactive(ChannelHandlerContext context) {
            stop();
            context.fireChannelInactive();
        }

        private void start(ChannelHandlerContext context) {
            stop();
            pending = context.executor().schedule(() -> {
                context.close();
            }, timeout.toNanos(), TimeUnit.NANOSECONDS);
        }

        private void stop() {
            if (pending != null) {
                pending.cancel(false);
            }
        }
    }
}
