package local.pixellink;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

final class Endpoint {
    final String host;
    final int port;
    private Endpoint(String host, int port) { this.host=host; this.port=port; }
    private static final Pattern LABEL=Pattern.compile("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?");
    static Endpoint parse(String value) {
        String text=value.trim().toLowerCase(Locale.ROOT);
        URI uri=URI.create("tls://"+text);
        String host=uri.getHost();
        int port=uri.getPort()==-1?8766:uri.getPort();
        if(host==null || host.length()>253 || port<1 || port>65535 ||
                !(text.equals(host)||text.equals(host+":"+port)))throw new IllegalArgumentException();
        if(host.indexOf(':')<0){
            for(String label:host.split("\\.",-1))
                if(!LABEL.matcher(label).matches())throw new IllegalArgumentException();
            if(host.matches("[0-9.]+")){
                String[] octets=host.split("\\.");
                if(octets.length!=4)throw new IllegalArgumentException();
                for(String part:octets)if(part.length()>3||Integer.parseInt(part)>255)throw new IllegalArgumentException();
            }
        }
        return new Endpoint(host,port);
    }
    @Override public String toString(){return host+(port==8766?"":":"+port);}
}
