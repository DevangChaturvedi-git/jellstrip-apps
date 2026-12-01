use DynaLoader;
my $lib = DynaLoader::dl_load_file($ARGV[0], 0) or die "load";
my $fn = DynaLoader::dl_find_symbol($lib, $ARGV[1] // "jt_get") or die "sym";
DynaLoader::dl_install_xsub("main::run", $fn);
run();
