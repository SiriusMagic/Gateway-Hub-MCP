import DeviceInfo from 'react-native-device-info';

/**
 * User-Agent for outbound Hugging Face requests (API + model downloads).
 */
export const hfUserAgent = (): string =>
  `Arka/${DeviceInfo.getVersion()} (com.zirakusa.gatewayhub)`;
