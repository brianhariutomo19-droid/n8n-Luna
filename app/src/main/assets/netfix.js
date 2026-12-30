// Di Android, proot tidak boleh membaca daftar jaringan sehingga os.networkInterfaces() error.
const os = require('os');
const asli = os.networkInterfaces;
os.networkInterfaces = () => {
  try {
    return asli.call(os);
  } catch (e) {
    return {
      lo: [{ address: '127.0.0.1', netmask: '255.0.0.0', family: 'IPv4',
             mac: '00:00:00:00:00:00', internal: true, cidr: '127.0.0.1/8' }],
    };
  }
};
