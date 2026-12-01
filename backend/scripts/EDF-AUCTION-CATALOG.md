# Catálogo do leilão a partir do EDF

`V147__auction_edf_variants.sql` acrescenta 6.200 códigos válidos ausentes da carga
original V31. Inclui `iwluq47` (ASS-17-B Gigantes, revisão 47), com nível 47,
subtipo Launcher, ataque 1788–3805 e os efeitos do EDF.

A migração preenche `game_lua_item`, `item` e a extensão do tipo correspondente.
Compara códigos sem diferenciar maiúsculas de minúsculas. Não altera cadastros
existentes nem recria itens excluídos. A extensão é criada somente para os IDs
inseridos pela própria migração. O lock das duas tabelas impede uma criação
concorrente durante a reconciliação. A aplicação permanece responsável pelas
mesmas permissões de cadastro e leilão.

A seleção mantém as 13 famílias do catálogo original, equipamentos até nível 55,
`IsExist=1` e `IsExchange=1`. Outras famílias, registros sem código/nome válido e
os 11 códigos ambíguos do EDF ficam fora. Os aliases de relics já cadastrados
também são preservados, sem criar um segundo item para o mesmo alias.

Para regenerar, usar o leitor local verificado `edf_converter/item_tables.py`:

```text
python backend/scripts/generate-edf-auction-catalog.py --reader-dir <edf_converter> --item <Item.edf> --locale <en-gb/NDItem.edf> --output <nova-migracao.sql>
python backend/scripts/test_edf_auction_catalog.py
```

O gerador requer o leitor e os EDFs somente na preparação, não no servidor.
Os hashes das fontes estão no cabeçalho da migração. Não editar uma migração já
aplicada; alterações futuras devem gerar outro número Flyway livre.

Validação PostgreSQL e fluxo de busca:

```text
cd backend
mvn -Dtest=EdfAuctionCatalogIntegrationTest,AuctionItemLookupTest,ItemCategoryInferenceTest,TalicValidatorTest test
```

Usar banco de testes isolado configurado em `SPRING_DATASOURCE_URL`. O teste
aplica todas as migrações, consulta a variante pelo serviço real do leilão,
verifica os atributos, reaplica a importação e confere IDs/edições/exclusões.
O CI executa esses testes na suíte normal e os testes Python do gerador.

A correção está preparada para revisão. Nenhum deploy faz parte desta entrega.
