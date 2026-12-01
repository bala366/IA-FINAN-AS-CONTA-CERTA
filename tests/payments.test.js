const assert=require('node:assert/strict'), C=require('../app/src/main/assets/core.js'),D=require('../app/src/main/assets/dialog.js');
let s=C.fresh('test-payments');
const apply=ops=>{for(let op of ops){C.preview(s,op);s=C.apply(s,op).state;}};
const start=cmd=>D.start(s,cmd,null);
const answer=(r,cmd)=>{assert(r.flow,JSON.stringify(r));return D.answer(s,JSON.parse(JSON.stringify(r.flow)),cmd)};
let r=start('Cria conta Caixa e Banco');r=answer(r,'mil reais');r=answer(r,'dois mil reais');apply(r.ops);apply([{op:'account',name:'Sicredi',type:'bank',opening:300000}]);
// Full free-form operation; no mutation before confirmation.
r=start('Paguei com a conta Caixa cem reais de gasolina');assert.equal(r.ops[0].method,'Dinheiro');assert.equal(r.ops[0].amount,10000);assert.equal(r.ops[0].description,'gasolina');assert.equal(C.balance(s,1),100000);apply(r.ops);assert.equal(C.balance(s,1),90000);
// Direction, amount, method, account and description in separate turns.
r=start('Registre um lançamento');assert.equal(r.flow.item.amount,null);r=answer(r,'recebi');r=answer(r,'quinhentos reais');r=answer(r,'dinheiro em espécie');assert.equal(r.flow.item.account,1);r=answer(r,'venda de farinha');apply(r.ops);assert.equal(C.balance(s,1),140000);
r=start('Recebi 250 reais por Pix');assert.equal(r.flow.item.account,null);r=answer(r,'Caixa');assert(r.flow);r=answer(r,'Sicredi');r=answer(r,'venda');apply(r.ops);assert.equal(C.balance(s,3),325000);
for(const [phrase,method] of [['no cartão de débito','Cartão de débito'],['no boleto','Boleto'],['por transferência','Transferência'],['por TED','Transferência'],['por DOC','Transferência'],['por depósito','Depósito'],['por débito automático','Débito automático'],['por outro meio','Outro']]){r=start('Paguei 10 reais de energia '+phrase+' no Banco');assert.equal(r.ops[0].method,method,phrase);assert.equal(r.ops[0].account,2);assert.equal(r.ops[0].description,'energia',phrase);apply(r.ops);}
r=start('Paguei gasolina');r=answer(r,'cem reais');r=answer(r,'cartão de débito');r=answer(r,'Banco');assert.equal(r.ops[0].description,'gasolina');apply(r.ops);
r=start('Paguei 200 reais de mercadoria no cartão de crédito');assert.match(r.msg,/debitado/);let reject=answer(r,'pendente');assert(!reject.ops&&!reject.flow);r=answer(r,'liquidado');r=answer(r,'Banco');apply(r.ops);assert.equal(s.entries.at(-1).method,'Cartão de crédito');
r=start('Recebi 300 reais de venda em cheque no Banco');assert.match(r.msg,/compensado/);r=answer(r,'liquidado');apply(r.ops);assert.equal(s.entries.at(-1).method,'Cheque');
r=start('Paguei 50 reais de gasolina no cartão');assert.match(r.msg,/crédito ou de débito/);r=answer(r,'débito');r=answer(r,'Banco');apply(r.ops);
// Transfer paired; consolidated result unchanged, per-account results reflect the movement.
const total=()=>s.accounts.reduce((v,a)=>v+C.balance(s,a.id),0);const before=total(),b1=C.balance(s,1),b2=C.balance(s,2);r=start('Transferi 200 reais do Caixa para o Banco');assert.equal(r.ops[0].from,1);assert.equal(r.ops[0].to,2);apply(r.ops);let id=s.entries.at(-1).id;assert.equal(C.balance(s,1),b1-20000);assert.equal(C.balance(s,2),b2+20000);assert.equal(total(),before);let rep=D.report(s,{account:0,from:'1900-01-01',to:'2199-12-31',filter:'Todos'});assert.equal(rep.transferIn,20000);assert.equal(rep.transferOut,20000);assert.equal(rep.closing,before);assert.equal(rep.income-rep.expense,before-600000);let one=D.report(s,{account:1,from:'1900-01-01',to:'2199-12-31',filter:'Todos'});assert.equal(one.closing,C.balance(s,1));assert.equal(one.transferOut,20000);apply([{op:'edit',id,changes:{amount:15000}}]);assert.equal(total(),before);assert.equal(C.balance(s,1),b1-15000);apply([{op:'delete',id}]);assert.equal(C.balance(s,1),b1);assert.equal(C.balance(s,2),b2);assert.equal(s.entries.filter(e=>e.transfer_id&&e.deleted).length,2);
r=start('Transferir');r=answer(r,'Caixa');r=answer(r,'Caixa');assert.match(r.msg,/diferente/);r=answer(r,'Banco');r=answer(r,'10 reais');assert.equal(r.ops[0].amount,1000);
assert.equal(C.snapshot(s,'a').entries.find(e=>e.id===1).method,'Dinheiro');
console.log('Testes de pagamentos, diálogo completo, confirmação prévia e transferências: OK');
