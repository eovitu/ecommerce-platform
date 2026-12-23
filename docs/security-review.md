# Revisão de código e segurança

Feita em 22/12/2026, uma vez depois da fase 2 e outra depois da fase 4, cobrindo os serviços, as bibliotecas, o Compose, os scripts e o CI. A fase 8 repete o processo com a loja e a fila virtual.

Foi usado: leitura de todo o código por área, Gitleaks, OSV-Scanner (dependências e imagens) e ataques contra a API no ar. O Find Security Bugs rodou só na primeira. O Semgrep não foi executado.

## Mudanças das fases 5 e 6

A revisão completa da loja e do painel fica para a fase 8. O que já mudou:

- O endereço para onde a loja volta depois do login recusa caracteres de controle. Sem isso, um link preparado levava a pessoa para outro site.
- O envio de foto de produto é a única rota que aceita mais de 64 KB no gateway: até 6 MB, em até 30 s, e só com o papel ADMIN no `catalog`.
- As avaliações são públicas para leitura. Não há rota para criar uma.
- A loja é servida com uma política de conteúdo que só aceita scripts e estilos do próprio endereço.

## Segunda revisão, depois da fase 4

Nenhuma falha de gravidade alta. As correções de código têm teste, menos o número de threads e os índices novos do banco.

| Gravidade | Problema | Correção |
|---|---|---|
| Média | Uma conta gratuita podia renovar a sessão sem parar e gravar milhões de linhas por dia no banco | Limite de 60 renovações por minuto por endereço |
| Média | Repetir uma reposição de estoque depois de um timeout somava duas vezes, e a loja venderia unidades que não existem | `Idempotency-Key` obrigatória |
| Média | Reindexação com defeito ficava em andamento para sempre e congelava a busca | Falha, e o índice no ar continua recebendo mudanças |
| Média | Produto recusado pelo índice fazia falhar a reindexação que o consertaria | O índice novo decide |
| Baixa | Conexão com cabeçalho enviado a conta-gotas ficava aberta sem prazo | 90 s para o cabeçalho e 60 s de ociosidade |
| Baixa | Chaves de idempotência nunca eram apagadas, e a limpeza de tentativas de login não acompanhava um pico | Limpeza em lotes, até acabar |
| Baixa | Expiração e pagamento dividiam uma thread, e um pico de uma atrasava a outra | Três threads, e a liquidação continua enquanto houver lote cheio |
| Baixa | Repetição do checkout devolvia o horário antigo, e o contador da loja recomeçaria do início | Horário atual |
| Baixa | Dois scripts punham senha na linha de comando | Ambiente e entrada padrão |
| Baixa | O Maven era baixado sem conferência | SHA-256 fixado, conferido com o SHA-512 publicado |
| Baixa | Um teste sobre a queda do `identity` passava mesmo sem a proteção que dizia testar | Refeito. Sem a proteção, ele falha |

Na busca foram tentados sintaxe de consulta, JSON, caractere nulo, HTML, número gigante, página fora do limite, ordenação por script e caminho codificado para a rota de admin. Tudo foi tratado como texto ou recusado com 401, 404 ou 422.

## Primeira revisão, depois da fase 2

Cada item de código tem um teste que falhava antes da correção.

| Gravidade | Problema | Correção |
|---|---|---|
| Alta | Corpo sem limite de tamanho. Uma requisição anônima de 90 MB no login esgotaria a memória do `identity`, e um pedido com 100 mil itens deixou o `order` a 100% de CPU por minutos | O gateway recusa acima de 64 KB com 413, e o pedido aceita até 100 itens |
| Alta | Quem derrubasse a conexão no meio do envio contava como falha do serviço. Cerca de 15 tentativas tiravam o login do ar para todos | O gateway recebe o corpo inteiro, em até 10 s, antes de chamar o serviço |
| Média | O gateway, único serviço exposto, alcançava o banco, o Kafka e a API do Connect, os dois últimos sem senha | Três redes internas. O gateway só alcança as aplicações |
| Média | Token com chave inventada recebia 503 em vez de 401 e enchia o log | 401 quando há chaves em cache, 503 só quando não há nenhuma |
| Média | Banco em modo somente leitura mandaria todos os eventos para o dead letter topic | Tratado como dependência fora do ar: espera e tenta de novo |
| Média | Depois de 7 dias, um novo reenvio repetiria os eventos já reenviados | A posição do reenvio dura 31 dias |
| Média | `.env` e chave dos tokens herdavam as permissões da pasta, abertas a outras contas da máquina | `dev.ps1` deixa o acesso só com o usuário, o sistema e os administradores |
| Baixa | Quem copiasse um refresh token e o usasse em 10 s mantinha uma sessão paralela sem ser notado | Só uma das cópias continua, e o uso da outra revoga a sessão |
| Baixa | Repetir uma compra ainda em andamento podia responder "preço mudou" para um pedido que seria criado | A repetição espera a primeira terminar |
| Baixa | Só 100 reservas vencidas voltavam ao estoque a cada 5 s | O worker continua enquanto houver lote cheio |
| Baixa | A cópia de produtos não podia ser refeita depois de 7 dias | Os tópicos de produto e estoque guardam sempre o último estado |
| Baixa | Serviço sem chaves para validar o token respondia 401, e o cliente entraria de novo à toa | 503 |
| Baixa | Caractere nulo no motivo da reposição dava 503; nome aceitava `×` e quebra de linha | 422 |

Também mudou: contêineres sem privilégios do Linux que não usam e com limite de processos; serviços Java com disco somente leitura; pacotes do Alpine atualizados na construção da imagem; limite de conexões por usuário do banco; e a prova de concorrência deixou de receber as senhas que não usa.

## O que foi atacado e resistiu

Token sem assinatura ou com papel trocado, cadastro como ADMIN, leitura e pagamento do pedido de outra pessoa, rotas de admin com conta comum, injeção de SQL, cursor adulterado, caminhos codificados para chegar ao actuator, origem estranha no CORS e no refresh, `X-Forwarded-For` falso para fugir do bloqueio de senha, e diferença de tempo entre conta existente e inexistente.

Nenhum revisor encontrou forma de vender a mais, devolver estoque duas vezes ou perder evento.

## Resolvido na fase 3

Quem soubesse um e-mail podia manter a conta bloqueada errando a senha 10 vezes a cada 15 minutos. Agora um endereço para em 10 falhas e a conta só bloqueia com 50, então um endereço sozinho não bloqueia a conta de outra pessoa. O gateway também limita o login a 30 por minuto por endereço.

## O que continua aberto

- No Docker Desktop os visitantes podem aparecer com um só endereço. Nesse caso, 10 senhas erradas bloqueiam o login de todos por 15 minutos. Com vários endereços, ainda dá para chegar às 50 falhas e bloquear a conta de outra pessoa.
- As imagens oficiais de terceiros têm pacotes com falhas conhecidas. Pelo OSV-Scanner: PostgreSQL 79 registros, Redis 18, Kafka 74 e Connect 78, sem contar os pacotes do sistema do Connect, que o scanner não lê. No Elasticsearch são 346, inflados por avisos de outros produtos da Red Hat. A correção depende de novas versões das imagens. Nenhuma é alcançável de fora do Docker, e essa avaliação de alcance foi feita por leitura, sem teste. As cinco imagens do projeto não têm falha conhecida, mas o Java dentro delas não é coberto pelo scanner.
- O cadastro responde que o e-mail já tem conta. Evitar isso exige confirmação por e-mail.
- O usuário do Debezium pode ler pelo WAL todas as mudanças dos bancos `catalog` e `orders`, porque o PostgreSQL não limita isso por tabela.
- `catalog`, `order` e `search` alcançam a API do Connect, que não tem senha. Quem tomasse um deles poderia criar um conector e obter a senha do Debezium.
- A CI não roda Gitleaks, varredura de imagens nem as provas de queda.
- O `compose.yaml` é só para uso local: cookie sem `Secure`, contas e dados de exemplo ligados. Publicar exige outra configuração.
- As imagens são fixadas por versão, sem digest, e ninguém avisa sobre versões novas.
- Falta escolher a licença do repositório antes de torná-lo público.
