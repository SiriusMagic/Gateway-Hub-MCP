const {sinRevisar} = require('../analizar-apk');

const limpio = {
  puertosJava: ['Ljava/net/ServerSocket;->close'],
  puertosNativos: {},
  hosts: ['huggingface.co', 'react.dev'],
};

describe('sinRevisar', () => {
  it('acepta solo lo revisado', () => {
    expect(sinRevisar(limpio)).toEqual([]);
  });

  it('avisa de un puerto o de un destino nuevos', () => {
    expect(
      sinRevisar({
        puertosJava: ['Ljava/net/ServerSocket;-><init>'],
        puertosNativos: {'lib/arm64-v8a/libx.so': ['bind', 'listen']},
        hosts: ['ejemplo.com', 'constructor'],
      }),
    ).toEqual([
      'Ljava/net/ServerSocket;-><init>',
      'lib/arm64-v8a/libx.so: bind, listen',
      'ejemplo.com',
      'constructor',
    ]);
  });
});
