-- Demo participants and accounts. Every name, IBAN and number here is invented.
insert into banks (code, name, debit_limit) values
    ('ALFA', 'Alfa Sandbox Bank', 100000.00),
    ('BETA', 'Beta Sandbox Bank', 100000.00),
    ('GAMA', 'Gama Sandbox Bank', 50000.00),
    ('DELT', 'Delta Sandbox Bank', 20000.00);

insert into accounts (bank_code, iban, holder_name, holder_type, balance, azqr_merchant_id) values
    ('ALFA', 'AZ00ALFA00000000000000000001', 'Aysel Məmmədova', 'PERSON', 500.00, null),
    ('BETA', 'AZ00BETA00000000000000000002', 'Rəşad Həsənov', 'PERSON', 50.00, null),
    ('DELT', 'AZ00DELT00000000000000000003', 'Nigar Əliyeva', 'PERSON', 1000.00, null),
    ('GAMA', 'AZ00GAMA00000000000000000004', 'Kafe Ləzzət MMC', 'BUSINESS', 0.00, '123456789');

insert into aliases (type, value, account_id)
select 'PHONE', '+994551112233', id from accounts where iban = 'AZ00ALFA00000000000000000001'
union all
select 'EMAIL', 'aysel@example.az', id from accounts where iban = 'AZ00ALFA00000000000000000001'
union all
select 'PHONE', '+994702223344', id from accounts where iban = 'AZ00BETA00000000000000000002'
union all
select 'FIN', '5ABC123', id from accounts where iban = 'AZ00DELT00000000000000000003'
union all
select 'VOEN', '1234567891', id from accounts where iban = 'AZ00GAMA00000000000000000004';
