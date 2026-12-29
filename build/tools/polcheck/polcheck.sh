# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

D=$(cd "$(dirname "$0")" && pwd)
R=$(cd "$D/../../.." && pwd)
LD_LIBRARY_PATH="$D/lib" exec "$D/polcheck" "$2" $R/firmware/pixel5/x/system/system/etc/selinux/plat_sepolicy.cil $R/firmware/pixel5/x/system/system/etc/selinux/mapping/202504.cil $R/firmware/pixel5/x/system/system/etc/selinux/mapping/202504.compat.cil $R/firmware/pixel5/x/system/system/etc/selinux/plat_sepolicy_genfs_202504.cil "$1" $R/firmware/pixel5/x/system_ext/etc/selinux/mapping/202504.cil $R/firmware/pixel5/x/system_ext/etc/selinux/mapping/202504.compat.cil $R/firmware/pixel5/x/product/etc/selinux/product_sepolicy.cil $R/firmware/pixel5/x/product/etc/selinux/mapping/202504.cil $R/firmware/samsung/x/vendor/etc/selinux/plat_pub_versioned.cil $R/firmware/samsung/x/vendor/etc/selinux/vendor_sepolicy.cil
