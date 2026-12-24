import React from 'react';
import {Image} from 'react-native';

interface ArkaMarkProps {
  size: number;
  /** Omit where a nearby text already names the app: it is then decorative. */
  accessibilityLabel?: string;
}

/** Arka's rings, the same artwork as the launcher icon. */
export const ArkaMark: React.FC<ArkaMarkProps> = ({
  size,
  accessibilityLabel,
}) => (
  <Image
    source={require('../../assets/arka/arka-mark.png')}
    style={{width: size, height: size, borderRadius: size * 0.23}}
    resizeMode="contain"
    accessible={!!accessibilityLabel}
    accessibilityRole="image"
    accessibilityLabel={accessibilityLabel}
    importantForAccessibility={accessibilityLabel ? 'yes' : 'no'}
  />
);
